package com.termux.ui.ide;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import java.util.function.Consumer;
import org.w3c.dom.*;

/** Bounded source-set values/styles; external AAPT ranks directories and resolution changes only render copies. */
public final class IdeLayoutStyles {
    static final int FILE_LIMIT=32, BYTE_LIMIT=512*1024, STYLE_LIMIT=128, ITEM_LIMIT=1024, PARENT_LIMIT=16;
    static final class Style {
        final String parent;final Map<String,String> items;final Set<String> literals;
        Style(String parent,Map<String,String> items){this(parent,items,Collections.emptySet());}
        Style(String parent,Map<String,String> items,Set<String> literals){this.parent=parent;this.items=Collections.unmodifiableMap(new LinkedHashMap<>(items));this.literals=Collections.unmodifiableSet(new HashSet<>(literals));}
    }
    public final Map<String,String> values;
    public final String namespace;
    public final com.termux.ide.plugin.api.ResourcePlugin.Snapshot originalValues;
    final Map<String,Style> definitions;
    public final List<String> names,warnings;
    private IdeLayoutStyles(Map<String,String> values,Map<String,Style> definitions,Collection<String> warnings) {this(values,definitions,warnings,null);}
    private IdeLayoutStyles(Map<String,String> values,Map<String,Style> definitions,Collection<String> warnings,com.termux.ide.plugin.api.ResourcePlugin.Snapshot originalValues) {
        this.originalValues=originalValues;this.namespace=originalValues instanceof com.termux.ide.plugin.api.ResourcePlugin.ModuleSnapshot?((com.termux.ide.plugin.api.ResourcePlugin.ModuleSnapshot)originalValues).namespace():"";
        this.values=Collections.unmodifiableMap(new LinkedHashMap<>(values));
        this.definitions=Collections.unmodifiableMap(new LinkedHashMap<>(definitions));
        this.names=Collections.unmodifiableList(new ArrayList<>(definitions.keySet()));
        this.warnings=Collections.unmodifiableList(new ArrayList<>(warnings));
    }
    String local(String reference){return com.termux.ide.plugin.api.ResourcePlugin.Namespace.local(namespace,reference);}
    static IdeLayoutStyles empty(){return new IdeLayoutStyles(Collections.emptyMap(),Collections.emptyMap(),Collections.emptyList());}
    static IdeLayoutStyles read(File project,File layout)throws Exception {
        File resourceDirectory = layout.getParentFile().getParentFile().getCanonicalFile();
        return read(project,layout,Collections.singletonList(new File(resourceDirectory,"values")));
    }
    /** Directories are ordered from weakest to strongest using the external AAPT selector. */
    static IdeLayoutStyles read(File project,File layout,List<File> directories)throws Exception {return read(project,layout,directories,null,null);}
    static IdeLayoutStyles read(File project,File layout,List<File> directories,com.termux.ide.plugin.api.ResourcePlugin compiler,android.content.res.Configuration requested)throws Exception {return read(project,layout,directories,compiler,requested,null);}
    static IdeLayoutStyles read(File project,File layout,List<File> directories,com.termux.ide.plugin.api.ResourcePlugin compiler,android.content.res.Configuration requested,IdeDiagnosticsSnapshot receipt)throws Exception {return read(project,layout,directories,compiler,requested,receipt,"");}
    static IdeLayoutStyles read(File project,File layout,List<File> directories,com.termux.ide.plugin.api.ResourcePlugin compiler,android.content.res.Configuration requested,IdeDiagnosticsSnapshot receipt,String namespace)throws Exception {
        Map<String,String> sources=new LinkedHashMap<>();Builder builder=new Builder(namespace);File root=project.getCanonicalFile(),res=layout.getParentFile().getParentFile().getCanonicalFile();
        if(!res.getPath().startsWith(root.getPath()+File.separator)){builder.warn("values outside project");return builder.result(compiler,requested,sources);}
        int count=0,total=0;
        for(File directory:directories){
            if(!directory.getAbsoluteFile().getParentFile().equals(res)||!directory.getName().matches("values(?:-[A-Za-z0-9_+.-]+)?")||!directory.getCanonicalFile().equals(directory.getAbsoluteFile())){builder.warn("values directory symlink or outside resource root");continue;}
            builder.beginDirectory();File[] files=directory.listFiles();if(files==null)continue;Arrays.sort(files,Comparator.comparing(File::getName));
            for(File file:files) {
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Resource snapshot cancelled");
                if(!file.getName().endsWith(".xml"))continue;
                if(++count>FILE_LIMIT){builder.warn("values file limit");return builder.result(compiler,requested,sources);}
                if(!file.isFile()||!file.getCanonicalFile().equals(file.getAbsoluteFile())){builder.warn(file.getName()+" (values symlink or not a file)");continue;}
                if(file.length()>IdeLayoutResources.FILE_LIMIT){builder.warn(file.getName()+" (values file size limit)");continue;}
                try(InputStream in=IdeResourceInputs.open(file,receipt,IdeLayoutResources.FILE_LIMIT);ByteArrayOutputStream bytes=new ByteArrayOutputStream()) {
                    byte[] buffer=new byte[4096];int size;
                    while((size=in.read(buffer))!=-1){if(bytes.size()+size>IdeLayoutResources.FILE_LIMIT)throw new IOException("values size limit");bytes.write(buffer,0,size);}
                    if(total+bytes.size()>BYTE_LIMIT){builder.warn("values byte limit");continue;}
                    total+=bytes.size();String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
                    builder.accept(IdeLayoutDocument.parse(text).getDocumentElement());sources.put(directory.getName()+"/"+file.getName(),text);
                }catch(InterruptedIOException error){throw error;}catch(Exception error){builder.warn(file.getName()+" (invalid values XML)");}
            }
        }
        return builder.result(compiler,requested,sources);
    }
    /** Consume the original merger's bounded virtual files through the same existing style parser. */
    static IdeLayoutStyles read(Map<String,String> files,List<String> folders)throws Exception{return read(files,folders,null,null);}
    static IdeLayoutStyles read(Map<String,String> files,List<String> folders,com.termux.ide.plugin.api.ResourcePlugin compiler,android.content.res.Configuration requested)throws Exception{return read(files,folders,compiler,requested,"");}
    static IdeLayoutStyles read(Map<String,String> files,List<String> folders,com.termux.ide.plugin.api.ResourcePlugin compiler,android.content.res.Configuration requested,String namespace)throws Exception{
        Map<String,String> sources=new LinkedHashMap<>();Builder builder=new Builder(namespace);int count=0,total=0;
        for(String folder:folders){builder.beginDirectory();for(Map.Entry<String,String> file:files.entrySet()){
            if(!file.getKey().startsWith(folder+"/"))continue;
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Resource snapshot cancelled");
            byte[] bytes=file.getValue().getBytes(StandardCharsets.UTF_8);if(++count>FILE_LIMIT||bytes.length>IdeLayoutResources.FILE_LIMIT||total+bytes.length>BYTE_LIMIT)throw new IOException("Merged values snapshot limit");
            total+=bytes.length;builder.accept(IdeLayoutDocument.parse(file.getValue()).getDocumentElement());sources.put(file.getKey(),file.getValue());
        }}return builder.result(compiler,requested,sources);
    }
    private static final class Builder {
        final String namespace;Builder(String namespace){this.namespace=namespace;}
        final Map<String,String> values=new LinkedHashMap<>();final Map<String,Style> styles=new LinkedHashMap<>();
        final Set<String> duplicate=new HashSet<>(),declaredStyles=new HashSet<>();final Set<String> warnings=new LinkedHashSet<>(),legacyWarnings=new LinkedHashSet<>();boolean legacy;int styleCount,itemCount;
        void beginDirectory(){declaredStyles.clear();duplicate.clear();}
        void warn(String message){Set<String> target=legacy?legacyWarnings:warnings;if(target.size()<32)target.add(message);}
        IdeLayoutStyles result(){Set<String> all=new LinkedHashSet<>(warnings);all.addAll(legacyWarnings);return new IdeLayoutStyles(values,styles,all);}
        IdeLayoutStyles result(com.termux.ide.plugin.api.ResourcePlugin compiler,android.content.res.Configuration requested,Map<String,String> sources)throws InterruptedIOException{
            if(compiler==null)return result();
            try{
                com.termux.ide.plugin.api.ResourcePlugin.Snapshot snapshot;
                if(!namespace.isEmpty()){
                    if(!(compiler instanceof com.termux.ide.plugin.api.ResourcePlugin.ModuleCompiler))throw new IOException("Update designer plugin for module resource namespaces");
                    snapshot=((com.termux.ide.plugin.api.ResourcePlugin.ModuleCompiler)compiler).compileModule(requested,namespace,Collections.unmodifiableMap(sources));
                }else snapshot=compiler.compile(requested,Collections.unmodifiableMap(sources));
                if(snapshot==null)return result();
                if(snapshot instanceof com.termux.ide.plugin.api.ResourcePlugin.StyleSnapshot){
                    Map<String,Style> compiled=new LinkedHashMap<>();
                    for(Map.Entry<String,com.termux.ide.plugin.api.ResourcePlugin.Style> entry:((com.termux.ide.plugin.api.ResourcePlugin.StyleSnapshot)snapshot).styles().entrySet()){
                        Map<String,String> items=new LinkedHashMap<>();Set<String> literals=new HashSet<>();
                        for(Map.Entry<String,com.termux.ide.plugin.api.ResourcePlugin.Value> item:entry.getValue().items.entrySet()){items.put(item.getKey(),item.getValue().text);if(item.getValue().literalString)literals.add(item.getKey());}
                        compiled.put(entry.getKey(),new Style(entry.getValue().parent,items,literals));
                    }
                    return new IdeLayoutStyles(snapshot.values(),compiled,warnings,snapshot);
                }
                Set<String> all=new LinkedHashSet<>(warnings);all.addAll(legacyWarnings);return new IdeLayoutStyles(snapshot.values(),styles,all,snapshot);
            }catch(InterruptedIOException cancelled){throw cancelled;}catch(AbstractMethodError oldPayload){return result();}catch(IOException invalid){warn("values compiler: "+invalid.getMessage());return result();}
        }
        void accept(Element root) {legacy=true;try{
            if(!IdeLayoutExpansion.plain(root,"resources")){warn("values root must be resources");return;}
            for(Element resource:IdeLayoutDocument.children(root)) {
                String tag=resource.getTagName(),name=resource.getAttribute("name");if(name.isEmpty())continue;
                if(Arrays.asList("string","color","dimen","bool","integer").contains(tag)&&IdeLayoutDocument.children(resource).isEmpty()) {
                    if(values.size()<256)values.put("@"+tag+"/"+name,tag.equals("string")?resource.getTextContent():resource.getTextContent().trim());else warn("values entry limit");
                } else if(IdeLayoutExpansion.plain(resource,"style")) {
                    if(!name.matches("[A-Za-z_][A-Za-z0-9_.]*")){warn("invalid style name");continue;}
                    if(++styleCount>STYLE_LIMIT){warn("style count limit");continue;}
                    String key="@style/"+name;
                    if(declaredStyles.contains(key)||duplicate.contains(key)){styles.remove(key);duplicate.add(key);warn(key+" (duplicate)");continue;}
                    List<Element> items=IdeLayoutDocument.children(resource);
                    if(items.size()>64||itemCount+items.size()>ITEM_LIMIT){warn(key+" (style item limit)");continue;}
                    itemCount+=items.size();Map<String,String> attributes=new LinkedHashMap<>();
                    for(Element item:items) {
                        String attribute=item.getAttribute("name");
                        if(!IdeLayoutExpansion.plain(item,"item")||!IdeLayoutDocument.children(item).isEmpty()||!attribute.matches("(?:[A-Za-z_][A-Za-z0-9_.]*:)?[A-Za-z_][A-Za-z0-9_.]*")){warn(key+" (invalid style item)");continue;}
                        if(attributes.containsKey(attribute))warn(key+"/"+attribute+" (duplicate item)");
                        attributes.put(attribute,item.getTextContent().trim());
                    }
                    String parent=resource.hasAttribute("parent")?resource.getAttribute("parent").trim():name.contains(".")?name.substring(0,name.lastIndexOf('.')):"";
                    declaredStyles.add(key);styles.put(key,new Style(parent,attributes));
                }
            }
        }finally{legacy=false;}}
    }
    static final class Resolver {
        private final IdeLayoutStyles source;private final Consumer<String> warn;
        private final Map<String,Map<String,String>> cache=new HashMap<>();private final Map<String,Integer> depths=new HashMap<>();
        private final Map<String,Set<String>> nativeStyles;private final Map<String,Set<String>> literalCache=new HashMap<>();
        String local(String reference){return source.local(reference);}
        Set<String> literals(String reference){return literalCache.getOrDefault(local(reference),Collections.emptySet());}
        private void set(Element copy,String reference,String key,String value){IdeLayoutLiterals.set(copy,key,value,literals(reference).contains(key));}
        Resolver(IdeLayoutStyles source,Consumer<String> warn){this(source,warn,Collections.emptyMap());}
        Resolver(IdeLayoutStyles source,Consumer<String> warn,Map<String,Set<String>> nativeStyles){this.source=source;this.warn=warn;this.nativeStyles=nativeStyles;}
        private static String canonicalNative(String reference){return reference.startsWith("android:style/")?"@"+reference:reference.startsWith("android:")?"@android:style/"+reference.substring(8):reference;}
        private boolean nativeKnown(String reference){String canonical=canonicalNative(reference);for(Set<String> names:nativeStyles.values())if(names.contains(canonical))return true;return false;}
        boolean selectedStyle(String reference){
            if(reference.matches("@style/[A-Za-z_][A-Za-z0-9_.]*"))return true;
            return source.originalValues instanceof com.termux.ide.plugin.api.ResourcePlugin.ModuleSnapshot
                && source.definitions.containsKey(reference)
                && reference.matches("@[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*:style/[A-Za-z_][A-Za-z0-9_.]*");
        }
        Map<String,String> items(String reference){reference=local(reference);
            if(reference.isEmpty()||reference.equals("@null"))return Collections.emptyMap();
            if(IdeLayoutProgress.styleId(reference)!=0||nativeKnown(reference))return Collections.emptyMap();
            if(!selectedStyle(reference)){warn.accept(reference+" (unsupported style)");return null;}
            return resolve(reference,new LinkedHashSet<>());
        }
        Map<String,String> themeItems(String reference){
            reference=local(reference);
            if(reference.isEmpty()||reference.equals("@null")||reference.matches("@android:style/[A-Za-z_][A-Za-z0-9_.]*"))return Collections.emptyMap();
            return resolve(reference,new LinkedHashSet<>(),true);
        }
        Set<String> themeLiterals(String reference){return literalCache.getOrDefault("theme:"+local(reference),Collections.emptySet());}
        Element layout(Element source,IdeLayoutTheme parent){
            Element copy=IdeLayoutLiterals.copy(source,false);NamedNodeMap attributes=copy.getAttributes();
            for(int i=attributes.getLength()-1;i>=0;i--){Node attribute=attributes.item(i);if(!IdeLayoutDocument.ANDROID.equals(attribute.getNamespaceURI())||!attribute.getLocalName().startsWith("layout_"))copy.removeAttributeNode((Attr)attribute);}
            String reference=source.getAttribute("style").trim();
            String resolved=parent.resolve(reference);Map<String,String> items=reference.isEmpty()?null:parent.nativeTheme!=null&&parent.nativeTheme.hasWidgetResources()?themeItems(resolved):items(resolved);
            if(items!=null)for(Map.Entry<String,String> item:items.entrySet())if(item.getKey().startsWith("android:layout_")&&!copy.hasAttributeNS(IdeLayoutDocument.ANDROID,item.getKey().substring(8)))
                set(copy,resolved,item.getKey(),item.getValue());
            parent.layoutDefaults(copy);return copy;
        }
        private static final List<String> TEXT_ATTRIBUTES=Arrays.asList("textColor","textColorHint","textSize","textStyle","fontFamily","typeface","textAllCaps","letterSpacing");
        void apply(Element copy,IdeLayoutTheme theme) {
            if(theme.nativeTheme!=null&&theme.nativeTheme.hasWidgetResources())return;
            String reference=copy.getAttribute("style").trim();copy.removeAttribute("style");
            if(!reference.isEmpty()){
                reference=theme.resolve(reference);fill(copy,reference);
                nativeBase(copy,reference);
            }
            String tag=IdeLayoutDocument.shortTag(copy.getTagName()),defaultStyle=null;
            String progressDefault=tag.equals("ProgressBar")?"android:progressBarStyle":tag.equals("SeekBar")?"android:seekBarStyle":null;
            if(progressDefault!=null&&theme.has(progressDefault)){
                String fallback=theme.attribute(progressDefault);fill(copy,fallback);
                if(!copy.hasAttribute("style"))nativeBase(copy,fallback);
            }
            switch(tag){
                case "TextView":defaultStyle="android:textViewStyle";break;case "Button":defaultStyle="android:buttonStyle";break;
                case "EditText":defaultStyle="android:editTextStyle";break;case "CheckBox":defaultStyle="android:checkboxStyle";break;
                case "AutoCompleteTextView":case "MultiAutoCompleteTextView":defaultStyle="android:autoCompleteTextViewStyle";break;
                case "CheckedTextView":defaultStyle="android:checkedTextViewStyle";break;
                case "RadioButton":defaultStyle="android:radioButtonStyle";break;case "Switch":defaultStyle="android:switchStyle";break;
            }
            if(defaultStyle!=null){
                if(theme.has(defaultStyle))fill(copy,theme.attribute(defaultStyle));
                // Theme attributes, like XML and widget style attributes, override TextAppearance.
                List<String> defaults=new ArrayList<>(TEXT_ATTRIBUTES);defaults.add("textAppearance");
                for(String name:defaults)if(!copy.hasAttributeNS(IdeLayoutDocument.ANDROID,name)&&theme.has("android:"+name))
                    theme.copyAttribute(copy,"android:"+name,"android:"+name);
                String appearance=copy.getAttributeNS(IdeLayoutDocument.ANDROID,"textAppearance");
                boolean nativeText=theme.nativeTheme!=null&&theme.nativeTheme.hasTextResources();
                if(!appearance.isEmpty())copy.setUserData("ide.textAppearance",Boolean.TRUE,null);
                if(!nativeText)copy.removeAttributeNS(IdeLayoutDocument.ANDROID,"textAppearance");
                if(!appearance.isEmpty()&&!nativeText){
                    String resolved=theme.resolve(appearance);Map<String,String> items=items(resolved);
                    if(items!=null)for(Map.Entry<String,String> item:items.entrySet()){
                        String name=item.getKey();
                        if(!name.startsWith("android:")||!TEXT_ATTRIBUTES.contains(name.substring(8))){warn.accept(resolved+"/"+name+" (unsupported textAppearance item)");continue;}
                        if(!copy.hasAttributeNS(IdeLayoutDocument.ANDROID,name.substring(8)))set(copy,resolved,name,item.getValue());
                    }
                }
                if(!(nativeText&&!appearance.isEmpty())&&!copy.hasAttributeNS(IdeLayoutDocument.ANDROID,"textColor")&&theme.has("android:textColorPrimary"))
                    theme.copyAttribute(copy,"android:textColorPrimary","android:textColor");
            }
        }
        private void nativeBase(Element copy,String reference){reference=local(reference);
            String tag=IdeLayoutDocument.shortTag(copy.getTagName());Set<String> visited=new HashSet<>();
            for(int depth=0;depth<PARENT_LIMIT&&!reference.isEmpty()&&visited.add(reference);depth++){
                if(nativeKnown(reference)){
                    String canonical=canonicalNative(reference);
                    if(nativeStyles.getOrDefault(tag,Collections.emptySet()).contains(canonical))copy.setAttribute("style",canonical);
                    else warn.accept(reference+" (unsupported native style for "+tag+")");
                    return;
                }
                if(IdeLayoutProgress.styleId(reference)!=0){
                    if(IdeLayoutProgress.accepts(tag,reference))copy.setAttribute("style",IdeLayoutProgress.canonical(reference));
                    else warn.accept(reference+" (unsupported native style for "+tag+")");
                    return;
                }
                Style style=source.definitions.get(reference);if(style==null)return;String parent=style.parent;
                reference=local(parent.startsWith("@")||parent.startsWith("android:")?parent:parent.isEmpty()?"":"@style/"+parent);
            }
        }
        private void fill(Element copy,String reference){
            Map<String,String> items=items(reference);if(items==null)return;
            for(Map.Entry<String,String> item:items.entrySet()) {
                if(!item.getKey().matches("android:[A-Za-z_][A-Za-z0-9_]*")){warn.accept(reference+"/"+item.getKey());continue;}
                String local=item.getKey().substring(8);
                // Inflater theme selection is already complete; widget default styles cannot wrap a Context.
                if(local.equals("theme")||local.startsWith("layout_"))continue;
                if(!copy.hasAttributeNS(IdeLayoutDocument.ANDROID,local))set(copy,reference,item.getKey(),item.getValue());
            }
        }
        private Map<String,String> resolve(String reference,Set<String> visiting){return resolve(reference,visiting,false);}
        private Map<String,String> resolve(String reference,Set<String> visiting,boolean nativeTheme) {
            String cacheKey=nativeTheme?"theme:"+reference:reference;
            if(visiting.contains(reference)){warn.accept(reference+" (style parent cycle)");return null;}
            if(visiting.size()>=PARENT_LIMIT){warn.accept(reference+" (style parent depth limit)");return null;}
            if(cache.containsKey(cacheKey)){
                if(visiting.size()+depths.get(cacheKey)>PARENT_LIMIT){warn.accept(reference+" (style parent depth limit)");return null;}
                return cache.get(cacheKey);
            }
            Style style=source.definitions.get(reference);
            if(style==null){warn.accept(reference+" (missing style)");return Collections.emptyMap();}
            visiting.add(reference);Map<String,String> result=new LinkedHashMap<>();Set<String> literals=new HashSet<>();String parent=local(style.parent);int parentDepth=0;
            if(!parent.isEmpty()&&!parent.equals("@null")) {
                String local=selectedStyle(parent)?parent:parent.matches("[A-Za-z_][A-Za-z0-9_.]*")?"@style/"+parent:null;
                if(local==null){if(!(nativeTheme&&parent.matches("@android:style/[A-Za-z_][A-Za-z0-9_.]*"))&&IdeLayoutProgress.styleId(parent)==0&&!nativeKnown(parent))warn.accept(parent+" (unsupported style parent)");}
                else {
                    Map<String,String> inherited=resolve(local,visiting,nativeTheme);
                    if(inherited==null){visiting.remove(reference);return null;}
                    result.putAll(inherited);literals.addAll(nativeTheme?themeLiterals(local):literals(local));parentDepth=depths.getOrDefault(nativeTheme?"theme:"+local:local,0);
                }
            }
            result.putAll(style.items);literals.removeAll(style.items.keySet());literals.addAll(style.literals);visiting.remove(reference);
            if(result.size()>256){warn.accept(reference+" (resolved style item limit)");return null;}
            literalCache.put(cacheKey,Collections.unmodifiableSet(literals));cache.put(cacheKey,Collections.unmodifiableMap(result));depths.put(cacheKey,parentDepth+1);return cache.get(cacheKey);
        }
    }
}
