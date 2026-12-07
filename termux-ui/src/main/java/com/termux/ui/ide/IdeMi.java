package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** GDB/MI2 grammar: tokens, result/async records, nested tuples/lists and C strings. */
public final class IdeMi {
    public final String token, kind, text;
    public final char type;
    public final Map<String,Object> values;
    private IdeMi(String token,char type,String kind,String text,Map<String,Object> values) {
        this.token=token;this.type=type;this.kind=kind;this.text=text;this.values=values;
    }
    public static IdeMi parse(String line) throws IOException {
        if(line.length()>1024*1024)throw new IOException("MI record exceeds limit");
        Parser p=new Parser(line);
        int start=p.i;while(p.i<line.length()&&Character.isDigit(line.charAt(p.i)))p.i++;
        String token=line.substring(start,p.i);
        if(p.i==line.length())return null;
        char type=line.charAt(p.i++);
        if("~@&".indexOf(type)>=0) {
            String text=p.string();p.end();return new IdeMi(token,type,"",text,Collections.emptyMap());
        }
        if("^*+=".indexOf(type)<0)return null;
        String kind=p.word();Map<String,Object> values=new LinkedHashMap<>();
        while(p.i<line.length()) {p.take(',');p.pair(values,0);}
        return new IdeMi(token,type,kind,"",Collections.unmodifiableMap(values));
    }
    public static String quote(String value) {
        StringBuilder out=new StringBuilder("\"");
        for(byte b:value.getBytes(StandardCharsets.UTF_8)) {
            int v=b&255;
            if(v=='"'||v=='\\')out.append('\\').append((char)v);
            else if(v<32||v>=127)out.append(String.format(Locale.ROOT,"\\%03o",v));
            else out.append((char)v);
        }
        return out.append('"').toString();
    }
    @SuppressWarnings("unchecked") public static Map<String,Object> object(Object value) {
        return value instanceof Map?(Map<String,Object>)value:Collections.emptyMap();
    }
    @SuppressWarnings("unchecked") public static List<Object> list(Object value) {
        return value instanceof List?(List<Object>)value:Collections.emptyList();
    }
    public static String text(Map<String,Object> value,String key) {Object v=value.get(key);return v instanceof String?(String)v:"";}
    private static final class Parser {
        final String s;int i,items;
        Parser(String s){this.s=s;}
        void take(char c)throws IOException{if(i>=s.length()||s.charAt(i++)!=c)throw new IOException("Malformed MI record");}
        void end()throws IOException{if(i!=s.length())throw new IOException("Trailing MI input");}
        String word()throws IOException {
            int start=i;while(i<s.length()&&(Character.isLetterOrDigit(s.charAt(i))||"-_".indexOf(s.charAt(i))>=0))i++;
            if(i==start)throw new IOException("Missing MI identifier");return s.substring(start,i);
        }
        void pair(Map<String,Object> out,int depth)throws IOException {
            String key=word();take('=');if(out.containsKey(key))throw new IOException("Duplicate MI field");out.put(key,value(depth+1));
        }
        Object value(int depth)throws IOException {
            if(depth>32||++items>16384||i>=s.length())throw new IOException("Invalid MI nesting/size");
            char c=s.charAt(i);
            if(c=='"')return string();
            if(c=='{') {
                i++;Map<String,Object> result=new LinkedHashMap<>();
                if(i<s.length()&&s.charAt(i)=='}'){i++;return result;}
                for(;;){pair(result,depth);if(i<s.length()&&s.charAt(i)==','){i++;continue;}take('}');return result;}
            }
            if(c=='[') {
                i++;List<Object> result=new ArrayList<>();
                if(i<s.length()&&s.charAt(i)==']'){i++;return result;}
                for(;;) {
                    if(i<s.length()&&"\"{[".indexOf(s.charAt(i))>=0)result.add(value(depth+1));
                    else {Map<String,Object> pair=new LinkedHashMap<>();pair(pair,depth);result.add(pair);}
                    if(i<s.length()&&s.charAt(i)==','){i++;continue;}take(']');return result;
                }
            }
            throw new IOException("Invalid MI value");
        }
        String string()throws IOException {
            take('"');ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            while(i<s.length()) {
                char c=s.charAt(i++);if(c=='"')return new String(bytes.toByteArray(),StandardCharsets.UTF_8);
                if(c=='\\') {
                    if(i>=s.length())break;char escape=s.charAt(i++);
                    switch(escape) {
                        case 'n':bytes.write('\n');break;case 'r':bytes.write('\r');break;case 't':bytes.write('\t');break;
                        case 'b':bytes.write('\b');break;case 'f':bytes.write('\f');break;case 'v':bytes.write(11);break;case 'a':bytes.write(7);break;
                        case 'e':bytes.write(27);break; // GNU C escape used by styled GDB/MI streams.
                        case '\\':case '"':case '\'':bytes.write(escape);break;
                        case 'x': {
                            int v=0,n=0;while(i<s.length()&&Character.digit(s.charAt(i),16)>=0&&n<2){v=v*16+Character.digit(s.charAt(i++),16);n++;}
                            if(n==0)throw new IOException("Invalid MI hex escape");bytes.write(v);break;
                        }
                        default:
                            if(escape<'0'||escape>'7')throw new IOException("Invalid MI escape");
                            int v=escape-'0',n=1;while(n<3&&i<s.length()&&s.charAt(i)>='0'&&s.charAt(i)<='7'){v=v*8+s.charAt(i++)-'0';n++;}bytes.write(v);break;
                    }
                } else {
                    String chars=String.valueOf(c);
                    if(Character.isHighSurrogate(c)&&i<s.length()&&Character.isLowSurrogate(s.charAt(i)))chars+=s.charAt(i++);
                    byte[] raw=chars.getBytes(StandardCharsets.UTF_8);bytes.write(raw,0,raw.length);
                }
            }
            throw new IOException("Unterminated MI string");
        }
    }
}
