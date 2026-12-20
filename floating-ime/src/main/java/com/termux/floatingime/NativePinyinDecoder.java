package com.termux.floatingime;

import android.content.Context;
import java.io.*;
import java.security.MessageDigest;

/** Process-local AOSP decoder; all access, including background initialization, is serialized. */
final class NativePinyinDecoder implements PinyinDecoder {
    private static final Object LOCK=new Object();
    private static NativePinyinDecoder owner;
    private static final boolean AVAILABLE;
    private static final String DICTIONARY_SHA="6bf0bbde4e3134cce38d08524a9f4dc1af40435243c8e36b38eb68d1e14462b2";
    private int count;
    static {
        boolean loaded;
        try { System.loadLibrary("floating_pinyin"); loaded=true; }
        catch (UnsatisfiedLinkError | SecurityException e) { loaded=false; }
        AVAILABLE=loaded;
    }

    static File dictionary(Context context) throws IOException {
        File file=new File(context.getFilesDir(),"pinyin-"+DICTIONARY_SHA.substring(0,12)+".dat");
        if (file.isFile() && DICTIONARY_SHA.equals(hash(file))) return file;
        File temporary=File.createTempFile("pinyin-", ".tmp",context.getFilesDir());
        try {
            try(InputStream in=context.getAssets().open("dict_pinyin.dat"); FileOutputStream out=new FileOutputStream(temporary)) {
                byte[] buffer=new byte[16384]; int n;
                while((n=in.read(buffer))!=-1) out.write(buffer,0,n);
                out.getFD().sync();
            }
            if(!DICTIONARY_SHA.equals(hash(temporary))) throw new IOException("Dictionary integrity check failed");
            if(!temporary.renameTo(file)) throw new IOException("Cannot activate dictionary");
            return file;
        } finally { temporary.delete(); }
    }

    private static String hash(File file) throws IOException {
        try {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(InputStream in=new FileInputStream(file)) {
                byte[] buffer=new byte[16384]; int n;
                while((n=in.read(buffer))!=-1) digest.update(buffer,0,n);
            }
            StringBuilder result=new StringBuilder();
            for(byte b:digest.digest()) result.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
            return result.toString();
        } catch(java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    NativePinyinDecoder(File dictionary) throws IOException {
        synchronized(LOCK) {
            if(!AVAILABLE) throw new IOException("Pinyin library unavailable");
            if(owner!=null) throw new IOException("Pinyin decoder still in use");
            if(!dictionary.isFile() || !DICTIONARY_SHA.equals(hash(dictionary))) throw new IOException("Invalid pinyin dictionary");
            if(!openNative(dictionary.getAbsolutePath())) throw new IOException("Cannot open pinyin dictionary");
            owner=this;
        }
    }

    @Override public State search(String input) {
        synchronized(LOCK) { requireOwner(); count=searchNative(input); return state(); }
    }
    @Override public State choose(int index) {
        synchronized(LOCK) { requireOwner(); if(index>=0 && index<count) count=chooseNative(index); return state(); }
    }
    @Override public String candidate(int index) {
        synchronized(LOCK) { requireOwner(); return candidateNative(index); }
    }
    @Override public String[] spellings() {
        synchronized(LOCK) { requireOwner(); return spellingsNative(); }
    }
    private State state() {
        int[] s=stateNative();
        return new State(count,s[0],s[1],s[2],s[3],count>0?candidateNative(0):"");
    }
    private void requireOwner() { if(owner!=this) throw new IllegalStateException("Decoder closed"); }
    @Override public void close() {
        synchronized(LOCK) { if(owner==this) { closeNative(); owner=null; } }
    }
    private static native boolean openNative(String dictionary);
    private static native int searchNative(String input);
    private static native int chooseNative(int index);
    private static native String candidateNative(int index);
    private static native int[] stateNative();
    private static native void closeNative();
    private static native String[] spellingsNative();
}
