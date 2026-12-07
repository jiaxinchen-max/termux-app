package com.termux.ide.debug;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Version 1 private framed protocol. Program output never shares this stream. */
public final class DebugWire {
    public static final int VERSION = 1, LIMIT = 1024 * 1024;
    private DebugWire() { }
    public static List<String> read(InputStream stream) throws IOException {
        DataInputStream in = new DataInputStream(stream);
        int first = in.read();
        if (first < 0) return null;
        int length = (first << 24) | (in.readUnsignedByte() << 16) | (in.readUnsignedByte() << 8) | in.readUnsignedByte();
        if (length < 1 || length > LIMIT) throw new IOException("Invalid debug frame length");
        byte[] bytes = new byte[length]; in.readFully(bytes);
        String[] fields = new String(bytes, StandardCharsets.US_ASCII).split("\t", -1);
        if (fields.length > 16384) throw new IOException("Too many debug fields");
        List<String> result = new ArrayList<>(fields.length);
        try { for (String field : fields) result.add(new String(decode(field), StandardCharsets.UTF_8)); }
        catch (IllegalArgumentException invalid) { throw new IOException("Invalid debug field", invalid); }
        return result;
    }
    public static void write(OutputStream stream, List<String> fields) throws IOException {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < fields.size(); i++) {
            if (i != 0) text.append('\t');
            text.append(encode(fields.get(i).getBytes(StandardCharsets.UTF_8)));
        }
        byte[] bytes = text.toString().getBytes(StandardCharsets.US_ASCII);
        if (bytes.length < 1 || bytes.length > LIMIT) throw new IOException("Debug message exceeds limit");
        synchronized (stream) { DataOutputStream out = new DataOutputStream(stream); out.writeInt(bytes.length); out.write(bytes); out.flush(); }
    }
    // Keep the shared codec usable on the host's minimum API without Android
    // classes in the external JDK helper or reflective API calls.
    private static final String ALPHABET="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    private static String encode(byte[] bytes) {
        StringBuilder out=new StringBuilder((bytes.length+2)/3*4);
        for(int i=0;i<bytes.length;i+=3) {
            int a=bytes[i]&255,b=i+1<bytes.length?bytes[i+1]&255:0,c=i+2<bytes.length?bytes[i+2]&255:0;
            out.append(ALPHABET.charAt(a>>>2)).append(ALPHABET.charAt((a&3)<<4|b>>>4));
            out.append(i+1<bytes.length?ALPHABET.charAt((b&15)<<2|c>>>6):'=').append(i+2<bytes.length?ALPHABET.charAt(c&63):'=');
        }
        return out.toString();
    }
    private static byte[] decode(String text) {
        if(text.length()%4!=0)throw new IllegalArgumentException("Invalid Base64 length");
        ByteArrayOutputStream out=new ByteArrayOutputStream(text.length()/4*3);
        for(int i=0;i<text.length();i+=4) {
            int a=digit(text.charAt(i)),b=digit(text.charAt(i+1));char third=text.charAt(i+2),fourth=text.charAt(i+3);
            int c=third=='='?0:digit(third),d=fourth=='='?0:digit(fourth);
            if((third=='='&&(fourth!='='||(b&15)!=0))||(fourth=='='&&third!='='&&(c&3)!=0)||((third=='='||fourth=='=')&&i+4!=text.length()))throw new IllegalArgumentException("Invalid Base64 padding");
            out.write(a<<2|b>>>4);if(third!='=')out.write(b<<4|c>>>2);if(fourth!='=')out.write(c<<6|d);
        }
        return out.toByteArray();
    }
    private static int digit(char c){int n=ALPHABET.indexOf(c);if(n<0)throw new IllegalArgumentException("Invalid Base64 character");return n;}
    public static void write(OutputStream stream, String... fields) throws IOException { write(stream, Arrays.asList(fields)); }
}
