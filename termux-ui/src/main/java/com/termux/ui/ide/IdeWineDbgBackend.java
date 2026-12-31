package com.termux.ui.ide;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** WineDbg runs in the task's Wine prefix. Commands and its prompts stay on private FIFOs. */
@androidx.annotation.RequiresApi(26)
final class IdeWineDbgBackend implements IdeDebugBackend {
    private static final Pattern PROCESS = Pattern.compile("WineDbg starting on pid ([0-9a-f]+)");
    private static final Pattern EXIT = Pattern.compile("Process of pid=[0-9a-f]+ has terminated");
    private static final Pattern BREAK = Pattern.compile("(?m)^Breakpoint ([0-9]+) at (.+)$");
    private static final Pattern HIT = Pattern.compile("Stopped on breakpoint ([0-9]+)");
    private static final Pattern THREADS = Pattern.compile("(?m)^([0-9a-f]{8}) \\(D\\).*\\n((?:\\t[^\\n]*\\n?)*)");
    private static final Pattern THREAD = Pattern.compile("(?m)^\\t([0-9a-f]{8}) +[-0-9]+ *(<==)? *([^\\n]*)");
    private static final Pattern FRAME = Pattern.compile("(?m)^(?:=>|  )([0-9]+) 0x[0-9a-f]+\\s+([^\\n]+)");
    private static final Pattern LINE = Pattern.compile("\\[([^\\n\\[\\]]+):([0-9]+)\\]");
    private static final Pattern LOCAL = Pattern.compile("(?m)^\\t([^\\n=]+?)([A-Za-z_$][A-Za-z0-9_$]*)=([^\\n]*)");
    private final IdeDebugPipe pipe;
    private final Listener listener;
    private final CompletableFuture<Void> ready = new CompletableFuture<>();
    private final Object transport = new Object();
    private final Map<String, Map<String, String>> bindings = new HashMap<>();
    private volatile List<String> threads = Collections.emptyList();
    private volatile String processId = "", selectedThread = "";
    private volatile boolean paused, exited, closing;
    private volatile long epoch;
    private String stopReason;
    private boolean moving;
    private CompletableFuture<String> response;

    IdeWineDbgBackend(File directory, BooleanSupplier ended, Listener listener) throws IOException {
        this.listener = listener;
        pipe = new IdeDebugPipe(directory, false, "Wine-dbg>", this::prompt, ended, this::failed);
        pipe.start();
    }

    private void prompt(byte[] record) throws IOException {
        String output = new String(record, StandardCharsets.UTF_8).replace("\r", "");
        synchronized (transport) {
            if (closing) return;
            if (!ready.isDone()) {
                Matcher process = PROCESS.matcher(output);
                if (!process.find()) {
                    failed(new IOException("WineDbg could not start the executable. " + output.trim()));
                    return;
                }
                processId = String.format(Locale.ROOT, "%08x", Long.parseLong(process.group(1), 16));
                paused = true;
                ready.complete(null);
            } else if (response != null) {
                CompletableFuture<String> command = response;
                response = null;
                command.complete(output);
            } else if (moving) {
                moving = false;
                if (EXIT.matcher(output).find()) {
                    exited = true;
                    listener.event("exited", Collections.emptyList());
                    return;
                }
                Matcher breakpoint = HIT.matcher(output);
                stopReason = breakpoint.find() ? "Breakpoint " + breakpoint.group(1) : "WineDbg";
                pipe.text("info thread");
            } else if (stopReason != null) {
                threads = parseThreads(output);
                if (selectedThread.isEmpty()) {
                    failed(new IOException("WineDbg stopped without a debuggee thread."));
                    return;
                }
                paused = true;
                listener.event("stopped", Arrays.asList(Long.toString(++epoch), selectedThread, "", "-1", stopReason));
                stopReason = null;
            }
        }
    }

    private void failed(Exception error) {
        synchronized (transport) {
            ready.completeExceptionally(error);
            if (response != null) response.completeExceptionally(error);
            if (!closing && !exited) listener.event("failure", Collections.singletonList(IdeDebugSession.rootMessage(error)));
        }
    }

    private String query(String command) throws Exception {
        CompletableFuture<String> pending = new CompletableFuture<>();
        synchronized (transport) {
            if (closing || !paused || response != null) throw new IOException("WineDbg is not at a prompt.");
            response = pending;
            pipe.text(command);
        }
        try {
            return pending.get(5, TimeUnit.SECONDS);
        } catch (Exception error) {
            failed(error);
            throw error;
        }
    }

    private void resume(String command) throws IOException {
        synchronized (transport) {
            if (closing || !paused) throw new IOException("WineDbg is not paused.");
            paused = false;
            moving = true;
            listener.event("running", Collections.emptyList());
            pipe.text(command);
        }
    }

    @Override public boolean canPause() { return false; }

    @Override public synchronized List<String> call(String method, String... args) throws Exception {
        switch (method) {
            case "attach":
                ready.get(75, TimeUnit.SECONDS);
                break;
            case "start":
                resume("cont");
                break;
            case "breakpoints":
                if (paused) breakpoints(args);
                break;
            case "continue":
                checkEpoch(args[0]);
                resume("cont");
                break;
            case "step-over":
            case "step-into":
            case "step-out":
                checkEpoch(args[1]);
                selectThread(args[0]);
                resume(method.equals("step-over") ? "next" : method.equals("step-into") ? "step" : "finish");
                break;
            case "threads":
                return threads;
            case "stack":
                checkEpoch(args[1]);
                selectThread(args[0]);
                return parseStack(query("bt"));
            case "locals":
                checkEpoch(args[2]);
                selectThread(args[0]);
                if (!args[1].matches("[0-9]{1,4}")) throw new IOException("Invalid WineDbg frame.");
                query("frame " + args[1]);
                return parseLocals(query("info local"));
            case "children":
                break;
            case "close":
                synchronized (transport) {
                    closing = true;
                    if (exited || paused) pipe.text(exited ? "quit" : "kill\nquit");
                }
                break;
            default:
                throw new IOException("Unsupported WineDbg operation: " + method);
        }
        return Collections.emptyList();
    }

    private void checkEpoch(String requested) throws IOException {
        if (!paused || !Long.toString(epoch).equals(requested)) throw new IOException("WineDbg pause has changed.");
    }

    private void selectThread(String thread) throws Exception {
        if (thread.equals(selectedThread)) return;
        for (int i = 0; i < threads.size(); i += 3) {
            if (!threads.get(i).equals(thread)) continue;
            query("thread 0x" + thread);
            selectedThread = thread;
            return;
        }
        throw new IOException("WineDbg thread is unavailable.");
    }

    private void breakpoints(String[] args) throws Exception {
        String source = args[0];
        Map<String, String> current = bindings.computeIfAbsent(source, path -> new LinkedHashMap<>());
        List<String> lines = Arrays.asList(args).subList(1, args.length);
        for (String line : new ArrayList<>(current.keySet())) {
            if (!lines.contains(line)) query("delete break " + current.remove(line));
        }
        for (String line : lines) {
            if (!line.matches("[1-9][0-9]{0,6}")) throw new IOException("Invalid source line.");
            if (!source.matches("[^\\p{Cntrl}\"\\\\]+")) {
                listener.event("breakpoint", Arrays.asList(source, line, "unsupported path"));
                continue;
            }
            if (current.containsKey(line)) continue;
            Matcher binding = BREAK.matcher(query("break \"" + source + "\":" + line));
            if (binding.find()) {
                current.put(line, binding.group(1));
                listener.event("breakpoint", Arrays.asList(source, line, "verified", binding.group(2).trim()));
            } else listener.event("breakpoint", Arrays.asList(source, line, "unresolved"));
        }
    }

    private List<String> parseThreads(String output) {
        List<String> rows = new ArrayList<>();
        selectedThread = "";
        Matcher group = THREADS.matcher(output);
        while (group.find()) {
            if (!group.group(1).equals(processId)) continue;
            Matcher thread = THREAD.matcher(group.group(2));
            while (thread.find() && rows.size() < 300) {
                String id = thread.group(1);
                String name = thread.group(3).trim();
                if (thread.group(2) != null) selectedThread = id;
                Collections.addAll(rows, id, name.isEmpty() ? "Thread " + id : name, "paused");
            }
            break;
        }
        return rows;
    }

    private static List<String> parseStack(String output) {
        List<String> rows = new ArrayList<>();
        Matcher frame = FRAME.matcher(output);
        while (frame.find() && rows.size() < 400) {
            String detail = frame.group(2);
            Matcher line = LINE.matcher(detail);
            String source = "", number = "-1";
            if (line.find()) {
                source = line.group(1);
                number = line.group(2);
                detail = detail.substring(0, line.start()).trim();
            }
            Collections.addAll(rows, frame.group(1), detail, source, number);
        }
        return rows;
    }

    private static List<String> parseLocals(String output) {
        List<String> rows = new ArrayList<>();
        Matcher local = LOCAL.matcher(output);
        while (local.find() && rows.size() < 400)
            Collections.addAll(rows, local.group(2), local.group(3).trim(), local.group(1).trim(), "");
        return rows;
    }

    @Override public void close() {
        closing = true;
        pipe.close();
    }
}
