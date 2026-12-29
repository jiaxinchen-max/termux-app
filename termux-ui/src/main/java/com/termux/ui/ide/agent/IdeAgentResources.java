package com.termux.ui.ide.agent;

import java.io.InterruptedIOException;
import java.util.*;
import java.util.function.BooleanSupplier;

/** In-process leases for shared resources; model requests never acquire these locks. */
public final class IdeAgentResources {
    private static final List<Lease> leases=new ArrayList<>();
    private static final class Lease {
        final Object owner;final String token,key;
        Lease(Object owner,String token,String key){this.owner=owner;this.token=token;this.key=key;}
    }
    private IdeAgentResources(){}
    private static boolean overlaps(String a,String b){return a.equals(b)||a.startsWith(b+"/")||b.startsWith(a+"/");}
    private static boolean available(Object owner,String key){for(Lease lease:leases)if(lease.owner!=owner&&overlaps(key,lease.key))return false;return true;}
    public static synchronized void acquire(Object owner,String token,String key,BooleanSupplier cancelled,Runnable waiting)throws Exception {
        boolean notified=false;
        while(!available(owner,key)){
            if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("等待资源已取消");
            if(!notified){waiting.run();notified=true;}IdeAgentResources.class.wait(100);
        }
        if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("等待资源已取消");
        for(Lease lease:leases)if(lease.owner==owner&&lease.token.equals(token))return;
        leases.add(new Lease(owner,token,key));
    }
    public static synchronized void release(Object owner,String token){leases.removeIf(lease->lease.owner==owner&&lease.token.equals(token));IdeAgentResources.class.notifyAll();}
    public static synchronized Object transfer(Object owner,String token){
        Object next=new Object();List<Lease> moved=new ArrayList<>();
        for(Lease lease:leases)if(lease.owner==owner&&lease.token.equals(token))moved.add(new Lease(next,token,lease.key));
        leases.removeIf(lease->lease.owner==owner&&lease.token.equals(token));leases.addAll(moved);return next;
    }
    public static synchronized void releaseAll(Object owner){leases.removeIf(lease->lease.owner==owner);IdeAgentResources.class.notifyAll();}
    public static synchronized boolean busy(String key){for(Lease lease:leases)if(overlaps(key,lease.key))return true;return false;}
}
