package com.termux.ui.ide;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import androidx.core.content.ContextCompat;
import com.termux.ui.R;
import io.github.rosemoe.sora.widget.schemes.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.json.*;

/** Bounded, worker-only AndroidIDE editor palette loader. Language capture styles are separate. */
public final class IdeEditorColors {
    public static final int COMPLETION_TEXT_API=100,COMPLETION_TEXT_TYPE=101;
    private static final int FILE_LIMIT=64*1024,PROPERTY_LIMIT=4096,SCHEME_LIMIT=64;
    private static final Map<String,Integer> KEYS=new LinkedHashMap<>();
    private static final ExecutorService IO=Executors.newSingleThreadExecutor(task->{Thread thread=new Thread(task,"ide-editor-colors");thread.setDaemon(true);return thread;});
    static {
        KEYS.put("bg",EditorColorScheme.WHOLE_BACKGROUND);
        KEYS.put("line.current",EditorColorScheme.CURRENT_LINE);
        KEYS.put("line.divider",EditorColorScheme.LINE_DIVIDER);
        KEYS.put("line.num",EditorColorScheme.LINE_NUMBER);
        KEYS.put("line.num.current",EditorColorScheme.LINE_NUMBER_CURRENT);
        KEYS.put("line.num.bg",EditorColorScheme.LINE_NUMBER_BACKGROUND);
        KEYS.put("line.num.panel",EditorColorScheme.LINE_NUMBER_PANEL);
        KEYS.put("line.num.panel.text",EditorColorScheme.LINE_NUMBER_PANEL_TEXT);
        KEYS.put("text.normal",EditorColorScheme.TEXT_NORMAL);
        KEYS.put("text.selected",EditorColorScheme.TEXT_SELECTED);
        KEYS.put("text.cursor",EditorColorScheme.SELECTION_INSERT);
        KEYS.put("text.selection.handle",EditorColorScheme.SELECTION_HANDLE);
        KEYS.put("text.underline",EditorColorScheme.UNDERLINE);
        KEYS.put("text.matched.bg",EditorColorScheme.MATCHED_TEXT_BACKGROUND);
        KEYS.put("text.selected.bg",EditorColorScheme.SELECTED_TEXT_BACKGROUND);
        KEYS.put("snippet.bg.editing",EditorColorScheme.SNIPPET_BACKGROUND_EDITING);
        KEYS.put("snippet.bg.inactive",EditorColorScheme.SNIPPET_BACKGROUND_INACTIVE);
        KEYS.put("snippet.bg.related",EditorColorScheme.SNIPPET_BACKGROUND_RELATED);
        KEYS.put("scrollbar.thumb",EditorColorScheme.SCROLL_BAR_THUMB);
        KEYS.put("scrollbar.thumb.pressed",EditorColorScheme.SCROLL_BAR_THUMB_PRESSED);
        KEYS.put("scrollbar.track",EditorColorScheme.SCROLL_BAR_TRACK);
        KEYS.put("code.block.line",EditorColorScheme.BLOCK_LINE);
        KEYS.put("code.block.line.current",EditorColorScheme.BLOCK_LINE_CURRENT);
        KEYS.put("code.block.line.side",EditorColorScheme.SIDE_BLOCK_LINE);
        KEYS.put("completion.window.bg",EditorColorScheme.COMPLETION_WND_BACKGROUND);
        KEYS.put("completion.window.outline",EditorColorScheme.COMPLETION_WND_CORNER);
        KEYS.put("completion.window.text.label",EditorColorScheme.COMPLETION_WND_TEXT_PRIMARY);
        KEYS.put("completion.window.text.detail",EditorColorScheme.COMPLETION_WND_TEXT_SECONDARY);
        KEYS.put("completion.window.text.api",COMPLETION_TEXT_API);
        KEYS.put("completion.window.text.type",COMPLETION_TEXT_TYPE);
        KEYS.put("completion.window.item.current",EditorColorScheme.COMPLETION_WND_ITEM_CURRENT);
        KEYS.put("non_printable_char",EditorColorScheme.NON_PRINTABLE_CHAR);
        KEYS.put("highlighted.delimiters.underline",EditorColorScheme.HIGHLIGHTED_DELIMITERS_UNDERLINE);
        KEYS.put("highlighted.delimiters.bg",EditorColorScheme.HIGHLIGHTED_DELIMITERS_BACKGROUND);
        KEYS.put("highlighted.delimiters.fg",EditorColorScheme.HIGHLIGHTED_DELIMITERS_FOREGROUND);
    }
    public static final class Choice {
        public final String key,name;
        final String file;final boolean dark;
        Choice(String key,String name,String file,boolean dark){this.key=key;this.name=name;this.file=file;this.dark=dark;}
    }
    public static final class Palette {
        public final String key;public final boolean dark;
        private final Map<Integer,Integer> colors;
        final Map<String,Integer> definitions;
        final List<String> languageSources;
        Palette(String key,boolean dark,Map<Integer,Integer> colors){this(key,dark,colors,Collections.emptyMap(),Collections.emptyList());}
        Palette(String key,boolean dark,Map<Integer,Integer> colors,Map<String,Integer> definitions,List<String> sources){
            this.key=key;this.dark=dark;this.colors=Collections.unmodifiableMap(new LinkedHashMap<>(colors));
            this.definitions=Collections.unmodifiableMap(new LinkedHashMap<>(definitions));this.languageSources=Collections.unmodifiableList(new ArrayList<>(sources));
        }
        Palette withLanguageColors(Map<Integer,Integer> extra)throws IOException {
            if(extra.size()>2048)throw new IOException("Too many capture colors");Map<Integer,Integer> merged=new LinkedHashMap<>(colors);
            for(Map.Entry<Integer,Integer> color:extra.entrySet()){if(color.getKey()<1024||color.getKey()>=3072||color.getValue()==null)throw new IOException("Invalid capture color ID");merged.put(color.getKey(),color.getValue());}
            return new Palette(key,dark,merged,definitions,languageSources);
        }
        public EditorColorScheme create(){EditorColorScheme scheme=dark?new SchemeDarcula():new EditorColorScheme();for(Map.Entry<Integer,Integer> color:colors.entrySet())scheme.setColor(color.getKey(),color.getValue());if(!colors.containsKey(COMPLETION_TEXT_API))scheme.setColor(COMPLETION_TEXT_API,scheme.getColor(EditorColorScheme.COMPLETION_WND_TEXT_SECONDARY));if(!colors.containsKey(COMPLETION_TEXT_TYPE))scheme.setColor(COMPLETION_TEXT_TYPE,scheme.getColor(EditorColorScheme.COMPLETION_WND_TEXT_SECONDARY));return scheme;}
    }
    private IdeEditorColors(){}
    public static boolean validKey(String key){return key!=null&&key.matches("[\\p{L}\\p{N}][\\p{L}\\p{N}._ -]{0,63}");}
    public static File directory(Context context){return new File(context.getFilesDir(),"home/.termux/ide-schemes");}
    public static boolean systemDark(Context context){return(context.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;}
    public static EditorColorScheme defaults(Context context){
        boolean dark=systemDark(context);EditorColorScheme colors=dark?new SchemeDarcula():new EditorColorScheme();
        int surface=ContextCompat.getColor(context,R.color.local_games_background);
        colors.setColor(EditorColorScheme.WHOLE_BACKGROUND,surface);colors.setColor(EditorColorScheme.LINE_NUMBER_BACKGROUND,surface);colors.setColor(EditorColorScheme.LINE_DIVIDER,surface);
        colors.setColor(EditorColorScheme.TEXT_NORMAL,ContextCompat.getColor(context,R.color.local_games_on_surface));colors.setColor(EditorColorScheme.LINE_NUMBER,ContextCompat.getColor(context,R.color.local_games_on_surface_secondary));
        colors.setColor(EditorColorScheme.KEYWORD,Color.parseColor(dark?"#91BFFF":"#1757A0"));colors.setColor(EditorColorScheme.LITERAL,Color.parseColor(dark?"#AACD8A":"#387030"));colors.setColor(COMPLETION_TEXT_API,colors.getColor(EditorColorScheme.COMPLETION_WND_TEXT_SECONDARY));colors.setColor(COMPLETION_TEXT_TYPE,colors.getColor(EditorColorScheme.COMPLETION_WND_TEXT_SECONDARY));return colors;
    }
    public static List<Choice> list(Context context)throws IOException{return list(directory(context));}
    static List<Choice> list(File root)throws IOException {
        root=root.getCanonicalFile();File[] dirs=root.listFiles();if(dirs==null)return Collections.emptyList();Arrays.sort(dirs,Comparator.comparing(File::getName));
        List<Choice> choices=new ArrayList<>();int visited=0;
        for(File dir:dirs){if(++visited>SCHEME_LIMIT)break;if(!validKey(dir.getName())||dir.getName().endsWith("-dark"))continue;try{choices.add(metadata(root,dir.getName()));}catch(Exception ignored){}}
        return Collections.unmodifiableList(choices);
    }
    public static Future<?> readAsync(Context context,String key,Consumer<Palette> callback){
        File root=directory(context);boolean dark=systemDark(context),languageEnabled=IdeEditorSettings.load(context).treeSitter;
        return IO.submit(()->{Palette palette;try{
            palette=load(root,key,dark,languageEnabled);
            if(!palette.languageSources.isEmpty()){
                com.termux.ide.plugin.api.SyntaxPlugin plugin=IdeSyntaxPlugins.prepare(context.getApplicationContext(),
                    ()->Thread.currentThread().isInterrupted()?com.termux.ui.components.DownloadControl.Decision.CANCEL:com.termux.ui.components.DownloadControl.Decision.CONTINUE,(n,t)->{});
                if(!(plugin instanceof com.termux.ide.plugin.api.ThemedSyntaxPlugin))throw new IOException("Syntax plugin has no language palette capability");
                Map<Integer,Integer> colors=((com.termux.ide.plugin.api.ThemedSyntaxPlugin)plugin).languageColors(palette.definitions,palette.languageSources);
                palette=palette.withLanguageColors(colors);
            }
        }catch(Exception|LinkageError error){palette=null;}callback.accept(palette);});
    }
    static Palette load(File root,String key,boolean useDark)throws Exception {
        return load(root,key,useDark,false);
    }
    static Palette load(File root,String key,boolean useDark,boolean languages)throws Exception {
        check();root=root.getCanonicalFile();Choice choice=metadata(root,key);
        if(useDark&&new File(root,key+"-dark").exists())choice=metadata(root,key+"-dark");
        File dir=new File(root,choice.key);JSONObject document=json(read(resolve(dir,choice.file),FILE_LIMIT));
        Map<String,Integer> definitions=new HashMap<>();JSONObject defs=document.optJSONObject("definitions");
        if(document.has("definitions")&&defs==null)throw new IOException("Invalid color definitions");
        if(defs!=null){if(defs.length()>256)throw new IOException("Too many color definitions");Iterator<String> names=defs.keys();while(names.hasNext()){String name=names.next();definitions.put(name,hex(string(defs.get(name))));}}
        Object editor=document.opt("editor");JSONObject values;
        if(editor instanceof JSONObject)values=(JSONObject)editor;
        else if(editor instanceof String&&((String)editor).startsWith("@")&&((String)editor).length()>1)values=json(read(resolve(dir,((String)editor).substring(1)),FILE_LIMIT));
        else throw new IOException("Missing editor palette");
        if(values.length()>KEYS.size())throw new IOException("Too many editor colors");Map<Integer,Integer> colors=new LinkedHashMap<>();Iterator<String> names=values.keys();
        while(names.hasNext()){check();String name=names.next();Integer id=KEYS.get(name);if(id==null)throw new IOException("Unknown editor color key: "+name);String value=string(values.get(name));Integer color=value.startsWith("@")?definitions.get(value.substring(1)):hex(value);if(color==null)throw new IOException("Unknown color reference");if(id>=0)colors.put(id,color);}
        List<String> languageSources=new ArrayList<>();int sourceBytes=0;
        if(languages&&document.has("languages")){
            JSONArray specs=document.optJSONArray("languages");if(specs==null||specs.length()>16)throw new IOException("Invalid language palette list");
            for(int i=0;i<specs.length();i++){
                check();Object spec=specs.get(i);String source;
                if(spec instanceof JSONObject)source=spec.toString();
                else if(spec instanceof String&&((String)spec).startsWith("@")&&((String)spec).length()>1)source=read(resolve(dir,((String)spec).substring(1)),FILE_LIMIT);
                else throw new IOException("Invalid language palette reference");
                json(source);sourceBytes+=source.getBytes(StandardCharsets.UTF_8).length;
                if(sourceBytes>256*1024)throw new IOException("Language palette snapshots too large");languageSources.add(source);
            }
        }
        if(colors.isEmpty())throw new IOException("Empty editor palette");return new Palette(choice.key,choice.dark,colors,definitions,languageSources);
    }
    private static Choice metadata(File root,String key)throws IOException {
        check();if(!validKey(key))throw new IOException("Invalid scheme key");File dir=new File(root,key);
        if(!dir.isDirectory()||!dir.equals(dir.getCanonicalFile()))throw new IOException("Invalid scheme directory");
        Properties props=new Properties();props.load(new StringReader(read(resolve(dir,"scheme.prop"),PROPERTY_LIMIT)));
        String name=props.getProperty("scheme.name","Unknown"),file=props.getProperty("scheme.file","");
        try{if(Integer.parseInt(props.getProperty("scheme.version","0"))<1)throw new IOException("Invalid scheme version");}catch(NumberFormatException error){throw new IOException("Invalid scheme version",error);}
        if(name.trim().isEmpty()||name.length()>80||file.isEmpty())throw new IOException("Invalid scheme metadata");resolve(dir,file);
        return new Choice(key,name,file,"true".equalsIgnoreCase(props.getProperty("scheme.isDark","false")));
    }
    private static File resolve(File dir,String name)throws IOException {
        if(name.isEmpty()||name.length()>160||new File(name).isAbsolute())throw new IOException("Invalid scheme file reference");
        File file=new File(dir,name).getCanonicalFile();if(!file.getPath().startsWith(dir.getPath()+File.separator)||!file.isFile())throw new IOException("Scheme file leaves its directory or is missing");return file;
    }
    private static String read(File file,int limit)throws IOException {
        if(file.length()>limit)throw new IOException("Scheme file too large");
        try(InputStream input=new FileInputStream(file);ByteArrayOutputStream bytes=new ByteArrayOutputStream()){byte[] buffer=new byte[4096];int n;while((n=input.read(buffer))!=-1){check();if(bytes.size()+n>limit)throw new IOException("Scheme file grew too large");bytes.write(buffer,0,n);}return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes.toByteArray())).toString();}
    }
    private static JSONObject json(String text)throws Exception {
        int depth=0;boolean quote=false,escape=false;
        for(int i=0;i<text.length();i++){char c=text.charAt(i);if(quote){if(escape)escape=false;else if(c=='\\')escape=true;else if(c=='"')quote=false;}else if(c=='"')quote=true;else if(c=='{'||c=='['){if(++depth>32)throw new IOException("Scheme JSON too deep");}else if(c=='}'||c==']')depth--;}
        JSONTokener tokener=new JSONTokener(text);Object value=tokener.nextValue();if(!(value instanceof JSONObject)||tokener.nextClean()!=0)throw new IOException("Invalid scheme JSON document");return(JSONObject)value;
    }
    private static String string(Object value)throws IOException {if(!(value instanceof String))throw new IOException("Expected a color string");return(String)value;}
    private static int hex(String value)throws IOException {
        if(!value.matches("#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})"))throw new IOException("Invalid HEX color");
        String digits=value.substring(1);if(digits.length()==3){StringBuilder expanded=new StringBuilder();for(char c:digits.toCharArray())expanded.append(c).append(c);digits=expanded.toString();}if(digits.length()==6)digits="ff"+digits;return(int)Long.parseLong(digits,16);
    }
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Color scheme load cancelled");}
}
