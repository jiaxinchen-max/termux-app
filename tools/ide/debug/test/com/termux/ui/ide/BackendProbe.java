package com.termux.ui.ide;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Runs the actual Android FIFO clients on ART, without installing a replacement IDE APK. */
public final class BackendProbe {
    private static final BlockingQueue<List<String>> stops=new LinkedBlockingQueue<>();
    private static List<String> stopped()throws Exception {List<String> s=stops.poll(20,TimeUnit.SECONDS);if(s==null)throw new IOException("No stopped event");System.out.println("STOP "+s);return s;}
    private static void require(boolean value,String message)throws IOException{if(!value)throw new IOException(message);}
    public static void main(String[] args)throws Exception {
        File directory=new File(args[0]);boolean java=args[1].equals("java");
        IdeDebugBackend.Listener listener=(name,data)->{System.out.println("EVENT "+name+" "+data);if(name.equals("stopped"))stops.add(data);};
        int descriptorsBefore=new File("/proc/self/fd").list().length;
        IdeDebugBackend backend=java?new IdeJdiBackend(directory,()->false,listener):new IdeGdbBackend(directory,()->false,listener);
        try {
            Files.write(new File(directory,"client.ready").toPath(),new byte[]{1});
            List<String> stop;
            if(java) {
                File port=new File(directory,"port");for(int i=0;(!port.isFile()||port.length()==0)&&i<1000;i++)Thread.sleep(20);
                backend.call("attach",new String(Files.readAllBytes(port.toPath()),"UTF-8").trim(),"waiting");
                stop=stopped();backend.call("breakpoints","DebugSample.java","9");backend.call("continue",stop.get(0));stop=stopped();
            } else {
                File tty=new File(directory,"debug.tty");for(int i=0;(!tty.isFile()||tty.length()==0)&&i<1000;i++)Thread.sleep(20);
                backend.call("attach",args[2],new String(Files.readAllBytes(tty.toPath()),"UTF-8").trim());
                String line=args.length>5?args[5]:"8";
                backend.call("breakpoints",args[3],line);backend.call("start");stop=stopped();
                if(!stop.get(3).equals(line)){backend.call("continue",stop.get(0));stop=stopped();}
            }
            require(stop.get(4).contains("breakpoint"),"Did not hit user breakpoint");
            System.out.println("THREADS "+backend.call("threads"));System.out.println("STACK "+backend.call("stack",stop.get(1),stop.get(0)));
            List<String> locals=backend.call("locals",stop.get(1),"0",stop.get(0));System.out.println("LOCALS "+locals);require(locals.contains("value")&&locals.contains("7"),"Real local value missing");
            for(int i=0;i+3<locals.size();i+=4)if(!locals.get(i+3).isEmpty()){List<String> fields=backend.call("children",locals.get(i+3),"0","50",stop.get(0));System.out.println("CHILDREN "+locals.get(i)+" "+fields);if(locals.get(i).equals("pair")&&!fields.contains("number")&&!java){List<String> nested=new ArrayList<>(fields);for(int n=0;n+3<fields.size();n+=4)if(!fields.get(n+3).isEmpty())nested.addAll(backend.call("children",fields.get(n+3),"0","50",stop.get(0)));fields=nested;System.out.println("ACCESS_GROUP_FIELDS "+fields);}if(locals.get(i).equals("pair"))require(fields.stream().anyMatch(n->n.equals("number")||n.endsWith(".number"))&&fields.contains("42"),"Struct fields missing");if(locals.get(i).equals("values"))require(fields.contains("23"),"Array values missing");}
            for(String operation:Arrays.asList("step-into","step-over","step-out")) {
                backend.call(operation,stop.get(1),stop.get(0));List<String> old=stop;stop=stopped();require(!old.get(0).equals(stop.get(0)),"Pause epoch did not advance");System.out.println(operation+" "+stop);
                System.out.println("LOCALS "+backend.call("locals",stop.get(1),"0",stop.get(0)));
                try{backend.call("locals",old.get(1),"0",old.get(0));throw new IOException("Stale pause was accepted");}catch(IOException expected){if(expected.getMessage().equals("Stale pause was accepted"))throw expected;}
            }
            if(args.length>4&&args[4].equals("stop"))backend.call("close","terminate");
            else if(args.length>4&&args[4].equals("graphics")) {
                backend.call("continue",stop.get(0));Thread.sleep(350);backend.call("pause");stopped();backend.call("close","terminate");
            }
            else {
                backend.call("continue",stop.get(0));Thread.sleep(150);
                if(args.length>4&&args[4].equals("ctrlc"))Files.write(new File(directory,"interrupt.ready").toPath(),new byte[]{1});else backend.call("pause");
                stop=stopped();System.out.println("PAUSE_WHILE_INPUT "+stop);
                backend.call("continue",stop.get(0));Files.write(new File(directory,"input.ready").toPath(),new byte[]{1});
                Thread.sleep(400);backend.call("close","detach");
            }
            System.out.println("ART_FIFO_"+(java?"JDI":"GDB")+"_PASS");
        } finally {backend.close();}
        Thread.sleep(100);int readers=0;for(Thread t:Thread.getAllStackTraces().keySet())if(t.isAlive()&&t.getName().equals("ide-debug-events"))readers++;
        int descriptorsAfter=new File("/proc/self/fd").list().length;System.out.println("PIPE_FDS before="+descriptorsBefore+" after="+descriptorsAfter);
        for(File fd:new File("/proc/self/fd").listFiles())try{String destination=Files.readSymbolicLink(fd.toPath()).toString();require(!destination.startsWith(directory.getPath()+"/debug."),"A private debug pipe is still open: "+destination);}catch(NoSuchFileException enumerationFd){}
        require(descriptorsAfter<=descriptorsBefore+2,"Debug pipe descriptors leaked");
        require(readers==0,"Debug event reader leaked");System.out.println("DEBUG_EVENT_THREADS=0");
    }
}
