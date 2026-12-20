package com.termux.floatingime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/** Digit-to-syllable lattice. Every syllable remains reachable via explicit disambiguation. */
final class T9Composer {
    static final int MAX_DIGITS=24, MAX_PATHS=48, MAX_WORK=8192;
    private final Map<String,List<String>> syllables=new LinkedHashMap<>(), prefixes=new LinkedHashMap<>();
    private final List<String> fixed=new ArrayList<>();
    private String digits="",pinyin="";
    private List<String> options=Collections.emptyList();
    private int work;
    private static final Comparator<String> RANK=(a,b)->{
        int result=Integer.compare(segments(a),segments(b));return result!=0?result:a.compareTo(b);
    };

    T9Composer(String[] spellings) {
        for(String spelling:new TreeSet<>(java.util.Arrays.asList(spellings))) {
            String word=spelling.toLowerCase(Locale.ROOT);
            if(!word.matches("[a-z]{1,6}"))continue;
            add(syllables,code(word),word);
            for(int n=1;n<=word.length();++n)add(prefixes,code(word.substring(0,n)),word.substring(0,n));
        }
    }
    private static void add(Map<String,List<String>> index,String code,String value) {
        List<String> values=index.get(code);
        if(values==null){values=new ArrayList<>();index.put(code,values);}
        if(!values.contains(value))values.add(value);
    }
    static String code(String spelling) {
        StringBuilder result=new StringBuilder();
        for(char c:spelling.toLowerCase(Locale.ROOT).toCharArray()) {
            if(c<'a'||c>'z')return "";
            result.append(c<='c'?'2':c<='f'?'3':c<='i'?'4':c<='l'?'5':c<='o'?'6':c<='s'?'7':c<='v'?'8':'9');
        }
        return result.toString();
    }
    private static int segments(String s) {int n=s.isEmpty()?0:1;for(char c:s.toCharArray())if(c=='\'')n++;return n;}
    String digits(){return digits;}
    String pinyin(){return pinyin;}
    List<String> options(){return Collections.unmodifiableList(options);}
    int work(){return work;}
    boolean append(char digit) {
        if(digit<'2'||digit>'9'||digits.length()>=MAX_DIGITS)return false;
        digits+=digit;refresh();return true;
    }
    boolean backspace() {
        if(digits.isEmpty())return false;
        if(fixedLength()==digits.length() && !fixed.isEmpty())fixed.remove(fixed.size()-1);
        else digits=digits.substring(0,digits.length()-1);
        refresh();return true;
    }
    void choose(int index) {
        if(index<0||index>=options.size())return;
        fixed.add(options.get(index));refresh();
    }
    void consume(int characters) {
        String head=pinyin.substring(0,Math.min(pinyin.length(),Math.max(0,characters)));
        int consumed=head.replace("'","").length();
        digits=digits.substring(Math.min(digits.length(),consumed));fixed.clear();refresh();
    }
    void clear(){digits="";pinyin="";fixed.clear();options=Collections.emptyList();work=0;}
    private int fixedLength(){int n=0;for(String word:fixed)n+=word.length();return n;}
    private void refresh() {
        int consumed=fixedLength();
        String remaining=digits.substring(Math.min(consumed,digits.length()));
        ArrayList<String> choices=new ArrayList<>();
        for(int end=1;end<=Math.min(6,remaining.length());++end) {
            List<String> found=syllables.get(remaining.substring(0,end));
            if(found!=null)choices.addAll(found);
        }
        Collections.sort(choices,(a,b)->{int result=Integer.compare(b.length(),a.length());return result!=0?result:a.compareTo(b);});
        options=choices;
        List<List<String>> paths=new ArrayList<>();
        for(int i=0;i<=remaining.length();++i)paths.add(new ArrayList<>());
        paths.get(0).add("");work=0;
        outer:for(int start=0;start<remaining.length();++start) {
            for(int end=start+1;end<=Math.min(start+6,remaining.length());++end) {
                List<String> found=(end==remaining.length()?prefixes:syllables).get(remaining.substring(start,end));
                if(found==null)continue;
                for(String before:paths.get(start))for(String word:found) {
                    if(++work>MAX_WORK)break outer;
                    String path=before.isEmpty()?word:before+"'"+word;
                    if(path.length()+consumed+fixed.size()>InputSession.MAX_PINYIN)continue;
                    List<String> target=paths.get(end);
                    if(!target.contains(path)) {
                        target.add(path);Collections.sort(target,RANK);
                        if(target.size()>MAX_PATHS)target.remove(target.size()-1);
                    }
                }
            }
        }
        String tail=paths.get(remaining.length()).isEmpty()?"":paths.get(remaining.length()).get(0);
        StringBuilder builder=new StringBuilder();
        for(String word:fixed){if(builder.length()>0)builder.append('\'');builder.append(word);}
        String head=builder.toString();
        pinyin=head+(head.isEmpty()||tail.isEmpty()?"":"'")+tail;
        // Do not expose a shorter prediction as if it covered all digits. The user can disambiguate a syllable.
        if(!remaining.isEmpty() && tail.isEmpty())pinyin=head;
    }
}
