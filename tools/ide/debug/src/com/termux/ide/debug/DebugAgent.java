package com.termux.ide.debug;

import com.sun.jdi.*;
import com.sun.jdi.connect.*;
import com.sun.jdi.event.*;
import com.sun.jdi.request.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** JDI lives in a native JDK process, never in the Android VM. No user method is invoked. */
public final class DebugAgent {
    private VirtualMachine vm;
    private final Map<String, Set<Integer>> points = new LinkedHashMap<>();
    private final Map<String, ObjectReference> objects = new HashMap<>();
    private final Set<String> verified = new HashSet<>();
    private final Object lock = new Object();
    private final AtomicBoolean closing = new AtomicBoolean();
    private long epoch, lastThread;
    private boolean paused;
    private Thread events;
    public static void main(String[] ignored) throws Exception { new DebugAgent().serve(); }
    private void send(String... fields) throws IOException { DebugWire.write(System.out, fields); }
    private void event(String name, String... args) throws IOException {
        List<String> row = new ArrayList<>(Arrays.asList("0", "event", name));
        row.addAll(Arrays.asList(args)); DebugWire.write(System.out, row);
    }
    private void serve() throws Exception {
        Runtime.getRuntime().addShutdownHook(new Thread(this::dispose, "jdi-dispose"));
        send("0", "hello", Integer.toString(DebugWire.VERSION));
        try {
            for (List<String> message; (message = DebugWire.read(System.in)) != null;) {
                if (message.size() < 2) throw new IOException("Missing debug command");
                String id = message.get(0), method = message.get(1);
                try {
                    List<String> result = command(method, message.subList(2, message.size()));
                    List<String> response = new ArrayList<>(Arrays.asList(id, "result")); response.addAll(result);
                    DebugWire.write(System.out, response);
                    if (method.equals("close")) break;
                } catch (Exception failure) {
                    send(id, "error", failure.getClass().getSimpleName() + ": " + Objects.toString(failure.getMessage(), "Operation unavailable"));
                }
            }
        } finally { closing.set(true); dispose(); if (events != null) { events.interrupt(); events.join(1500); } }
    }
    private List<String> command(String method, List<String> a) throws Exception {
        if (method.equals("attach")) {
            if (vm != null || a.size() != 2 || !a.get(1).equals("waiting")) throw new IOException("Invalid attach");
            int port = Integer.parseInt(a.get(0)); if (port < 1 || port > 65535) throw new IOException("Invalid port");
            AttachingConnector connector = Bootstrap.virtualMachineManager().attachingConnectors().stream()
                .filter(c -> c.name().equals("com.sun.jdi.SocketAttach")).findFirst().orElseThrow(() -> new IOException("JDI SocketAttach missing"));
            Map<String, Connector.Argument> arguments = connector.defaultArguments();
            arguments.get("hostname").setValue("127.0.0.1"); arguments.get("port").setValue(Integer.toString(port));
            arguments.get("timeout").setValue("10000");
            try { vm = connector.attach(arguments); }
            catch (IOException connection) {
                throw new IOException("JDWP connection failed. Check that the target JVM is waiting on the requested port: " + connection.getMessage(), connection);
            }
            ClassPrepareRequest prepare = vm.eventRequestManager().createClassPrepareRequest();
            prepare.setSuspendPolicy(EventRequest.SUSPEND_ALL); prepare.enable();
            events = new Thread(this::events, "jdi-events"); events.setDaemon(true); events.start();
            return Arrays.asList(vm.name(), vm.version());
        }
        if (vm == null) throw new IOException("No debug connection");
        synchronized (lock) {
            switch (method) {
                case "breakpoints": {
                    String source = a.get(0); Set<Integer> lines = new TreeSet<>();
                    for (int i = 1; i < a.size(); i++) { int line = Integer.parseInt(a.get(i)); if (line < 1) throw new IOException("Invalid line"); lines.add(line); }
                    if (lines.size() > 512 || source.length() > 4096) throw new IOException("Too many breakpoints");
                    points.put(source, lines);verified.removeIf(key -> key.startsWith(source+":"));
                    for (BreakpointRequest request : new ArrayList<>(vm.eventRequestManager().breakpointRequests()))
                        if (source.equals(request.getProperty("source"))) vm.eventRequestManager().deleteEventRequest(request);
                    for (int line : lines) event("breakpoint", source, Integer.toString(line), "pending");
                    for (ReferenceType type : vm.allClasses()) bind(type, source, lines);
                    break;
                }
                case "pause":
                    if (!paused) { vm.suspend(); stopped(selectThread(), "pause"); }
                    break;
                case "continue":
                    requirePaused(a.get(0)); resume(); break;
                case "step-over": case "step-into": case "step-out": {
                    requirePaused(a.get(1)); ThreadReference thread = thread(a.get(0));
                    for (StepRequest request : new ArrayList<>(vm.eventRequestManager().stepRequests())) vm.eventRequestManager().deleteEventRequest(request);
                    int depth = method.equals("step-over") ? StepRequest.STEP_OVER : method.equals("step-into") ? StepRequest.STEP_INTO : StepRequest.STEP_OUT;
                    StepRequest request = vm.eventRequestManager().createStepRequest(thread, StepRequest.STEP_LINE, depth);
                    for (String prefix : Arrays.asList("java.*", "javax.*", "jdk.*", "sun.*", "com.sun.*", "android.*", "dalvik.*")) request.addClassExclusionFilter(prefix);
                    request.addCountFilter(1); request.setSuspendPolicy(EventRequest.SUSPEND_ALL); request.enable(); resume(); break;
                }
                case "threads": {
                    List<String> result = new ArrayList<>();
                    for (ThreadReference thread : vm.allThreads()) {
                        if (result.size() >= 4096) break;
                        result.add(Long.toString(thread.uniqueID())); result.add(thread.name());
                        result.add(thread.isSuspended() ? "paused" : "running");
                    }
                    return result;
                }
                case "stack": {
                    requirePaused(a.get(1)); List<String> result = new ArrayList<>();
                    List<StackFrame> frames = thread(a.get(0)).frames();
                    for (int i = 0; i < Math.min(128, frames.size()); i++) {
                        Location location = frames.get(i).location(); result.add(Integer.toString(i));
                        result.add(location.declaringType().name() + "." + location.method().name());
                        result.add(source(location)); result.add(Integer.toString(location.lineNumber()));
                    }
                    return result;
                }
                case "locals": {
                    requirePaused(a.get(2)); StackFrame frame = thread(a.get(0)).frame(Integer.parseInt(a.get(1)));
                    List<String> result = new ArrayList<>(); ObjectReference self = frame.thisObject();
                    if (self != null) variable(result, "this", self);
                    for (LocalVariable local : frame.visibleVariables()) {
                        if (result.size() >= 512) break; variable(result, local.name(), frame.getValue(local));
                    }
                    return result;
                }
                case "children": {
                    requirePaused(a.get(3)); ObjectReference reference = objects.get(a.get(0));
                    if (reference == null) throw new IOException("Expired variable handle");
                    int from = Integer.parseInt(a.get(1)), count = Integer.parseInt(a.get(2));
                    if (from < 0 || count < 1 || count > 100) throw new IOException("Invalid variable page");
                    List<String> result = new ArrayList<>();
                    if (reference instanceof ArrayReference) {
                        ArrayReference array = (ArrayReference) reference;
                        for (int i = from; i < Math.min((long)array.length(), (long)from + count); i++) variable(result, "[" + i + "]", array.getValue(i));
                    } else {
                        List<Field> fields = reference.referenceType().allFields();
                        for (int i = from; i < Math.min((long)fields.size(), (long)from + count); i++) variable(result, fields.get(i).declaringType().name() + "." + fields.get(i).name(), reference.getValue(fields.get(i)));
                    }
                    return result;
                }
                case "close":
                    closing.set(true);
                    if (!a.isEmpty() && a.get(0).equals("terminate")) vm.exit(0); else dispose();
                    break;
                default: throw new IOException("Unsupported debug method");
            }
        }
        return Collections.emptyList();
    }
    private void requirePaused(String expected) throws IOException {
        if (!paused || Long.parseLong(expected) != epoch) throw new IOException("Expired pause");
    }
    private ThreadReference thread(String id) throws IOException {
        long value = Long.parseLong(id);
        for (ThreadReference thread : vm.allThreads()) if (thread.uniqueID() == value) return thread;
        throw new IOException("Thread no longer exists");
    }
    private ThreadReference selectThread() {
        List<ThreadReference> threads = vm.allThreads();
        for (ThreadReference thread : threads) if (thread.uniqueID() == lastThread) return thread;
        for (ThreadReference thread : threads) if (thread.name().equals("main")) return thread;
        return threads.isEmpty() ? null : threads.get(0);
    }
    private void resume() throws IOException {
        paused = false; objects.clear(); event("running"); vm.resume();
    }
    private void stopped(ThreadReference thread, String reason) throws IOException {
        paused = true; epoch++; objects.clear();
        String source = "", line = "-1";
        if (thread != null) {
            lastThread = thread.uniqueID();
            try { Location location = thread.frame(0).location(); source = source(location); line = Integer.toString(location.lineNumber()); }
            catch (IncompatibleThreadStateException | IndexOutOfBoundsException ignored) { }
        }
        event("stopped", Long.toString(epoch), Long.toString(lastThread), source, line, reason);
    }
    private void bind(ReferenceType type, String source, Set<Integer> lines) throws IOException {
        try {
            int packageEnd=source.lastIndexOf('/'),typeEnd=type.name().lastIndexOf('.');
            String sourcePackage=packageEnd<0?"":source.substring(0,packageEnd),typePackage=typeEnd<0?"":type.name().substring(0,typeEnd).replace('.','/');
            if(!sourcePackage.equals(typePackage))return;
            boolean match = type.sourcePaths(null).stream().anyMatch(path -> path.replace('\\', '/').equals(source));
            if (!match) return;
            for (int line : lines) {
                List<Location> locations = type.locationsOfLine(line);
                for (Location location : locations) {
                    BreakpointRequest request = vm.eventRequestManager().createBreakpointRequest(location);
                    request.putProperty("source", source); request.setSuspendPolicy(EventRequest.SUSPEND_ALL); request.enable();
                }
                String key=source+":"+line;
                if (!locations.isEmpty()) {verified.add(key);event("breakpoint", source, Integer.toString(line), "verified");}
                else if(!verified.contains(key))event("breakpoint",source,Integer.toString(line),"unavailable");
            }
        } catch (AbsentInformationException ignored) { }
    }
    private static String source(Location location) {
        try { return location.sourcePath().replace('\\', '/'); } catch (AbsentInformationException absent) { return ""; }
    }
    private void variable(List<String> result, String name, Value value) {
        String text = "null", type = "", handle = "";
        if (value != null) {
            type = value.type().name();
            if (value instanceof StringReference) { String v = ((StringReference)value).value(); text = '"' + v.substring(0, Math.min(4096, v.length())) + '"'; }
            else if (value instanceof ObjectReference) {
                ObjectReference object = (ObjectReference)value;
                text = type + " @" + object.uniqueID();
                if (object instanceof ArrayReference) text += " [" + ((ArrayReference)object).length() + "]";
                if (objects.size() < 2048) { handle = epoch + ":" + object.uniqueID(); objects.put(handle, object); }
            } else text = value.toString();
        }
        result.add(name); result.add(text); result.add(type); result.add(handle);
    }
    private void events() {
        try {
            while (!closing.get()) {
                EventSet set = vm.eventQueue().remove(500); if (set == null) continue;
                synchronized (lock) {
                    boolean hold = false;
                    for (Event event : set) {
                        if (event instanceof ClassPrepareEvent) {
                            ReferenceType type = ((ClassPrepareEvent)event).referenceType();
                            for (Map.Entry<String, Set<Integer>> entry : points.entrySet()) bind(type, entry.getKey(), entry.getValue());
                        } else if (event instanceof BreakpointEvent || event instanceof StepEvent) {
                            if(!paused){stopped(((LocatableEvent)event).thread(), event instanceof StepEvent ? "step" : "breakpoint");hold=true;}
                        } else if (event instanceof VMStartEvent) {
                            if(!paused){stopped(((VMStartEvent)event).thread(), "entry");hold=true;}
                        } else if (event instanceof VMDeathEvent || event instanceof VMDisconnectEvent) {
                            closing.set(true); event("exited"); return;
                        }
                    }
                    if (!hold) set.resume();
                }
            }
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        catch (VMDisconnectedException disconnected) { try { event("exited"); } catch (IOException ignored) { } }
        catch (Exception error) { try { event("failure", error.toString()); } catch (IOException ignored) { } }
    }
    private void dispose() {
        VirtualMachine current = vm;
        if (current != null) try { current.dispose(); } catch (VMDisconnectedException ignored) { }
    }
}
