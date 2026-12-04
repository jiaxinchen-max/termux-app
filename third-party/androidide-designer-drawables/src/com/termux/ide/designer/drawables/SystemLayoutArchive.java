package com.termux.ide.designer.drawables;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.content.res.XmlResourceParser;
import android.graphics.Color;
import android.graphics.BitmapFactory;
import android.os.Process;
import android.util.Xml;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import com.termux.ide.plugin.api.LayoutArchivePlugin;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import org.xmlpull.v1.XmlPullParser;
import org.json.JSONObject;

/** Android's AAPT2 + resource table + LayoutInflater, behind bounded source-only input. */
public final class SystemLayoutArchive implements LayoutArchivePlugin.LinkedResourceIds {
    private static final String NAMESPACE_META="com.termux.ide.preview.namespace";
    private static final Set<String> VIEWS=names("WebView AbsoluteLayout LinearLayout FrameLayout RelativeLayout GridLayout RadioGroup ScrollView HorizontalScrollView ViewAnimator ViewSwitcher TextSwitcher ImageSwitcher ViewFlipper TextView Button EditText AutoCompleteTextView MultiAutoCompleteTextView CheckedTextView ImageView ImageButton CheckBox RadioButton Switch ProgressBar SeekBar RatingBar ToggleButton Spinner ListView GridView Chronometer TextClock DigitalClock NumberPicker CalendarView AnalogClock GestureOverlayView SurfaceView TextureView VideoView QuickContactBadge Space View");
    private static final Set<String> DRAWABLES=names("shape solid corners gradient padding stroke size selector item layer-list inset clip scale rotate level-list transition bitmap nine-patch vector group path clip-path ripple aapt:attr attr adaptive-icon background foreground monochrome");
    private static final Set<String> FORBIDDEN=names("class onClick inputMethod layoutAnimation stateListAnimator animateLayoutChanges autoStart");
    private static final Pattern STABLE_ID = Pattern.compile("([^\\s:/=]{1,255}):([a-z][a-z0-9_]*/[^\\s:/=]{1,255}) = (0x7[fF][0-9a-fA-F]{6})");

    @Override public File compile(File directory,Map<String,String> files,File aapt,File platform,Map<String,String> environment)throws IOException {
        try{JSONObject snapshot=new JSONObject();for(Map.Entry<String,String> file:files.entrySet())snapshot.put(file.getKey(),file.getValue());return compileSnapshot(directory,snapshot,aapt,platform,environment);}catch(org.json.JSONException invalid){throw new IOException("Invalid resource snapshot",invalid);}
    }

    @Override public File compileSnapshot(File directory,JSONObject input,File aapt,File platform,Map<String,String> environment)throws IOException {return compileModuleSnapshot(directory,input,"",aapt,platform,environment);}
    @Override public File compileModuleSnapshot(File directory,JSONObject input,String namespace,File aapt,File platform,Map<String,String> environment)throws IOException {
        return compileModule(directory,input,namespace,aapt,platform,environment,"");
    }
    private File compileModule(File directory,JSONObject input,String namespace,File aapt,File platform,Map<String,String> environment,String stableIds)throws IOException {
        NativeLayoutGraph graph=new NativeLayoutGraph();
        ArchiveSource source=preparePackage(input,namespace,graph);
        graph.validate();
        return compilePackage(directory,source,aapt,platform,environment,Collections.emptyList(),0x7f,stableIds);
    }
    @Override public File compilePackageSnapshot(File directory,JSONObject input,String namespace,List<com.termux.ide.plugin.api.ResourcePlugin.PackageValues> packages,File aapt,File platform,Map<String,String> environment)throws IOException {
        return compileLinkedPackageSnapshot(directory,input,namespace,packages,namespace,"",aapt,platform,environment);
    }
    @Override public File compileLinkedPackageSnapshot(File directory, JSONObject input, String namespace,
        List<com.termux.ide.plugin.api.ResourcePlugin.PackageValues> packages, String applicationId, String stableIds,
        File aapt, File platform, Map<String,String> environment) throws IOException {
        String previewIds = previewStableIds(applicationId, namespace, stableIds);
        if (packages.isEmpty()) return compileModule(directory, input, namespace, aapt, platform, environment, previewIds);
        return NativePackageArchives.compile(this, directory, input, namespace, packages, aapt, platform, environment, previewIds);
    }

    /** AAPT2 still owns allocation. Only translate the package prefix into the preview table's namespace. */
    private static String previewStableIds(String applicationId, String namespace, String stableIds) throws IOException {
        if (stableIds.isEmpty()) return "";
        if (applicationId.isEmpty() || namespace.isEmpty() || !com.termux.ide.plugin.api.ResourcePlugin.Namespace.valid(applicationId)
            || !com.termux.ide.plugin.api.ResourcePlugin.Namespace.valid(namespace)
            || stableIds.length() > MAX_SYMBOL_BYTES || stableIds.getBytes(StandardCharsets.UTF_8).length > MAX_SYMBOL_BYTES) {
            throw new IOException("Invalid linked resource IDs scope");
        }
        StringBuilder preview = new StringBuilder(stableIds.length());
        Set<String> names = new HashSet<>(), ids = new HashSet<>();
        try (BufferedReader reader = new BufferedReader(new StringReader(stableIds))) {
            String line;
            while ((line = reader.readLine()) != null) {
                check();
                Matcher match = STABLE_ID.matcher(line);
                if (!match.matches() || !match.group(1).equals(applicationId)
                    || !names.add(match.group(2)) || !ids.add(match.group(3).toLowerCase(Locale.ROOT))) {
                    throw new IOException("Invalid or duplicate linked resource ID");
                }
                preview.append(namespace).append(':').append(match.group(2)).append(" = ").append(match.group(3)).append('\n');
                if (preview.length() > MAX_SYMBOL_BYTES) throw new IOException("Linked resource IDs size limit");
            }
        }
        return preview.toString();
    }
    static final class ArchiveSource {
        final String namespace;
        final Map<String,byte[]> files;
        final Set<String> referencedPackages;
        ArchiveSource(String namespace,Map<String,byte[]> files,Set<String> referencedPackages){
            this.namespace=namespace;this.files=files;this.referencedPackages=referencedPackages;
        }
    }
    static ArchiveSource preparePackage(JSONObject input,String namespace,NativeLayoutGraph graph)throws IOException {
        if(!com.termux.ide.plugin.api.ResourcePlugin.Namespace.valid(namespace))throw new IOException("Invalid resource namespace");
        if(input.length()==0||input.length()>256)throw new IOException("Resource snapshot file limit");
        Map<String,String> xml=new TreeMap<>();Map<String,byte[]> files=new TreeMap<>();long pixels=0;int total=0;
        try{for(Iterator<String> keys=input.keys();keys.hasNext();){
            check();String path=keys.next();Object value=input.get(path);byte[] bytes;
            if(value instanceof String){String text=(String)value;if(text.length()>65536)throw new IOException("Resource XML limit");bytes=text.getBytes(StandardCharsets.UTF_8);xml.put(path,text);}
            else{
                boolean font=fontPath(path);
                if((!font&&!path.matches("(?:drawable|mipmap)(?:-[A-Za-z0-9_+.-]+)?/[a-z_][a-z0-9_]*(?:\\.9\\.png|\\.(?:png|jpg|jpeg|webp))"))||path.length()>256||!(value instanceof JSONObject))throw new IOException("Unsupported binary snapshot path");
                JSONObject binary=(JSONObject)value;Object encoded=binary.opt("base64");if(binary.length()!=1||!(encoded instanceof String)||((String)encoded).length()>1398104)throw new IOException("Invalid image snapshot data");
                String base64=(String)encoded;try{bytes=java.util.Base64.getDecoder().decode(base64);}catch(IllegalArgumentException invalid){throw new IOException("Invalid image base64",invalid);}
                if(bytes.length==0||bytes.length>1048576||!java.util.Base64.getEncoder().encodeToString(bytes).equals(base64))throw new IOException("Noncanonical or oversized image snapshot");
                if(font){
                    if(bytes.length<12||!((bytes[0]==0&&bytes[1]==1&&bytes[2]==0&&bytes[3]==0)||(bytes[0]=='O'&&bytes[1]=='T'&&bytes[2]=='T'&&bytes[3]=='O')))throw new IOException("Expected a local TrueType/OpenType font");
                }else{
                BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
                String mime=path.endsWith(".png")?"image/png":path.endsWith(".webp")?"image/webp":"image/jpeg";
                if(!mime.equals(bounds.outMimeType)||bounds.outWidth<1||bounds.outHeight<1||bounds.outWidth>2048||bounds.outHeight>2048||(pixels+=(long)bounds.outWidth*bounds.outHeight)>8L*1024*1024)throw new IOException("Invalid image type or decoded pixel limit");
                if(android.os.Build.VERSION.SDK_INT>=28)ImageHeaders.requireStatic(bytes);else if(path.endsWith(".webp"))throw new IOException("WebP preview requires Android 9+");
                }
            }
            if((total+=bytes.length)>6*1024*1024)throw new IOException("Resource snapshot byte limit");files.put(path,bytes);
        }}catch(org.json.JSONException invalid){throw new IOException("Invalid resource snapshot",invalid);}
        Set<String> binaryFonts=new HashSet<>();for(String path:files.keySet())if(fontPath(path))binaryFonts.add(fontName(path));
        for(String path:xml.keySet())if(path.startsWith("font/")||path.startsWith("font-"))binaryFonts.remove(fontName(path));
        Set<String> references=validate(xml,binaryFonts,namespace,graph);
        addWidgetProbes(xml,files);
        return new ArchiveSource(namespace,files,references);
    }
    File compilePackage(File directory,ArchiveSource source,File aapt,File platform,Map<String,String> environment,List<File> dependencies,int packageId,String stableIds)throws IOException {
        String namespace=source.namespace,resourcePackage=namespace.isEmpty()?PACKAGE:namespace;
        Map<String,byte[]> files=source.files;
        check();if(!aapt.canExecute()||!platform.isFile())throw new IOException("Prepare native AAPT2 and SDK platform android-34 first");
        String[] children=directory.list();if(!directory.isDirectory()||!directory.getAbsoluteFile().equals(directory.getCanonicalFile())||children==null||children.length!=0)throw new IOException("Expected an empty private resource task directory");
        File res=new File(directory,"res");if(!res.mkdir())throw new IOException("Cannot create resource snapshot");
        for(Map.Entry<String,byte[]> file:files.entrySet()){check();File target=new File(res,file.getKey());if(!target.getParentFile().isDirectory()&&!target.getParentFile().mkdirs())throw new IOException("Cannot create resource folder");Files.write(target.toPath(),file.getValue());}
        // Use the platform font loader; the transport does not implement SFNT parsing.
        for(String path:files.keySet())if(fontPath(path)){
            check();try{if(new android.graphics.Typeface.Builder(new File(res,path)).build()==null)throw new IOException("Invalid local font: "+path);}
            catch(RuntimeException invalid){throw new IOException("Cannot load local font: "+path,invalid);}
        }
        File manifest=new File(directory,"AndroidManifest.xml"),flat=new File(directory,"compiled.zip"),apk=new File(directory,"resources.apk");
        String metadata=namespace.isEmpty()?"":"<meta-data android:name='"+NAMESPACE_META+"' android:value='"+namespace+"'/>";
        Files.write(manifest.toPath(),("<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='"+resourcePackage+"'><uses-sdk android:minSdkVersion='26' android:targetSdkVersion='34'/><application android:hasCode='false'>"+metadata+"</application></manifest>").getBytes(StandardCharsets.UTF_8));
        run(directory,environment,aapt.getPath(),"compile","--dir",res.getPath(),"-o",flat.getPath());
        List<String> link=new ArrayList<>(Arrays.asList(aapt.getPath(),"link","-I",platform.getPath(),"--manifest",manifest.getPath()));
        if(!namespace.isEmpty())link.addAll(Arrays.asList("--rename-manifest-package",PACKAGE));
        if(packageId!=0x7f)link.addAll(Arrays.asList("--package-id",String.format(Locale.ROOT,"0x%02x",packageId),"--allow-reserved-package-id"));
        if(!stableIds.isEmpty()){
            File ids=new File(directory,"stableIds.txt");
            Files.write(ids.toPath(),stableIds.getBytes(StandardCharsets.UTF_8));
            link.addAll(Arrays.asList("--stable-ids",ids.getPath()));
        }
        for(File dependency:dependencies)link.addAll(Arrays.asList("-I",dependency.getPath()));
        link.addAll(Arrays.asList("-o",apk.getPath(),flat.getPath()));run(directory,environment,link.toArray(new String[0]));
        if(!apk.isFile()||apk.length()>4*1024*1024)throw new IOException("Resource archive size limit");check();return apk;
    }

    /** Public SDK header callback aborts before allocating pixels, including animated WebP. */
    private static final class ImageHeaders {
        private static final class HeaderRead extends RuntimeException { }
        static void requireStatic(byte[] bytes)throws IOException{
            try{android.graphics.Bitmap bitmap=android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes)),(decoder,info,source)->{if(info.isAnimated())throw new IllegalArgumentException("Animated images are not supported in static preview");throw new HeaderRead();});bitmap.recycle();throw new IOException("Missing image header callback");}
            catch(HeaderRead expected){}catch(IllegalArgumentException error){throw new IOException("Invalid or animated image resource",error);}
        }
    }

    @Override public File prepareFramework(File directory,File aapt,File platform,Map<String,String> environment)throws IOException {
        return FrameworkResourceArchive.prepare(directory,aapt,platform,environment);
    }
    static void run(File directory,Map<String,String> environment,String...command)throws IOException{
        check();ProcessBuilder builder=new ProcessBuilder(command).directory(directory).redirectErrorStream(true);builder.environment().clear();builder.environment().putAll(environment);java.lang.Process process=builder.start();
        final java.lang.Process child=process;ByteArrayOutputStream log=new ByteArrayOutputStream();
        Thread drain=new Thread(()->{try(InputStream input=child.getInputStream()){byte[] buffer=new byte[4096];int n;while((n=input.read(buffer))!=-1){synchronized(log){int keep=Math.min(n,16384-log.size());if(keep>0)log.write(buffer,0,keep);}}}catch(IOException ignored){}},"ide-aapt-output");drain.setDaemon(true);drain.start();
        try{if(!process.waitFor(60,TimeUnit.SECONDS))throw new IOException("Resource preview AAPT2 timed out");drain.join(2000);check();if(process.exitValue()!=0)throw new IOException("AAPT2: "+new String(log.toByteArray(),StandardCharsets.UTF_8));}
        catch(InterruptedException error){Thread.currentThread().interrupt();throw new InterruptedIOException("Resource preview cancelled");}
        finally{if(process.isAlive())process.destroyForcibly();reap(process);try{process.getInputStream().close();}catch(IOException ignored){}}
    }
    private static void reap(java.lang.Process process){boolean interrupted=Thread.interrupted();try{while(true)try{process.waitFor();return;}catch(InterruptedException ignored){interrupted=true;}}finally{if(interrupted)Thread.currentThread().interrupt();}}
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Resource preview cancelled");}

    /** Reject reflective entry points before any View/Drawable constructor can run. */
    private static boolean fontPath(String path){return path.matches("font(?:-[A-Za-z0-9_+.-]+)?/[a-z_][a-z0-9_]*\\.(?:ttf|otf)");}
    private static String fontName(String path){return path.substring(path.indexOf('/')+1,path.lastIndexOf('.'));}
    private static Set<String> validate(Map<String,String> files,Set<String> binaryFonts,String namespace,NativeLayoutGraph graph)throws IOException{
        if(files.isEmpty()||files.size()>256||!files.containsKey("layout/"+ROOT+".xml"))throw new IOException("Missing preview root or resource file limit");
        Set<String> references=new LinkedHashSet<>();int total=0;
        for(Map.Entry<String,String> file:files.entrySet()){
            check();String path=file.getKey(),text=file.getValue();if(path.length()>256||!path.matches("(?:values|layout|drawable|color|mipmap|font)(?:-[A-Za-z0-9_+.-]+)?/[a-z_][a-z0-9_]*\\.xml"))throw new IOException("Unsupported resource snapshot path: "+path);
            int size=text.getBytes(StandardCharsets.UTF_8).length;if(size>65536||(total+=size)>2*1024*1024||text.contains("<!DOCTYPE")||text.contains("<!ENTITY"))throw new IOException("Resource snapshot XML limit/declaration");
            boolean layout=path.startsWith("layout/")||path.startsWith("layout-"),drawable=path.startsWith("drawable/")||path.startsWith("drawable-")||path.startsWith("mipmap/")||path.startsWith("mipmap-"),font=path.startsWith("font/")||path.startsWith("font-");String name=path.substring(path.indexOf('/')+1,path.length()-4);int count=0,fontCount=0;
            boolean values=path.startsWith("values/")||path.startsWith("values-");
            List<String> includes=new ArrayList<>();
            try{
                XmlPullParser parser=Xml.newPullParser();parser.setInput(new StringReader(text));
                for(int event=parser.nextToken();event!=XmlPullParser.END_DOCUMENT;event=parser.nextToken()){
                    if(event==XmlPullParser.DOCDECL||event==XmlPullParser.ENTITY_REF)throw new IOException("Resource declarations/entities are disabled");if(event!=XmlPullParser.START_TAG)continue;
                    if(parser.getDepth()>40||++count>512)throw new IOException("Resource XML node/depth limit");String tag=parser.getName();
                    if(layout&&!VIEWS.contains(shortName(tag))&&!tag.equals("include")&&!tag.equals("merge"))throw new IOException("Unsupported native preview View: "+tag);
                    if(drawable&&!DRAWABLES.contains(tag))throw new IOException("Unsupported native preview Drawable: "+tag);
                    if(font){
                        int depth=parser.getDepth();if(!(depth==1&&tag.equals("font-family")||depth==2&&tag.equals("font")||depth==3&&tag.equals("axis")))throw new IOException("Unsupported local font-family element");
                        if(tag.equals("font")){String target=com.termux.ide.plugin.api.ResourcePlugin.Namespace.local(namespace,parser.getAttributeValue("http://schemas.android.com/apk/res/android","font"));if(target==null||!target.matches("@font/[a-z_][a-z0-9_]*")||!binaryFonts.contains(target.substring(6)))throw new IOException("Font families require direct local binary fonts");if(++fontCount>32)throw new IOException("Font-family entry limit");}
                    }
                    for(int i=0;i<parser.getAttributeCount();i++){
                        String attr=parser.getAttributeName(i),value=parser.getAttributeValue(i),ns=parser.getAttributeNamespace(i);int colon=value.indexOf(':');
                        if(font&&attr.startsWith("fontProvider"))throw new IOException("Downloadable font providers are unsupported in preview");
                        boolean framework="http://schemas.android.com/apk/res/android".equals(ns),bareClass=attr.equals("class")&&(ns==null||ns.isEmpty());
                        boolean frameworkItem=tag.equals("item")&&attr.equals("name")&&colon>0&&(value.startsWith("android:")||"http://schemas.android.com/apk/res/android".equals(parser.getNamespace(value.substring(0,colon))));
                        if(FORBIDDEN.contains(attr)&&(framework||bareClass)||frameworkItem&&FORBIDDEN.contains(value.substring(colon+1)))throw new IOException("Unsupported native preview attribute: "+(attr.equals("name")?value:attr));
                        if(!values){
                            com.android.aaptcompiler.ResourceName ref=NativeLayoutGraph.parseReference(value);
                            if(ref!=null&&ref.getPck()!=null&&!ref.getPck().isEmpty()&&!ref.getPck().equals(namespace)&&!ref.getPck().equals("android"))references.add(ref.getPck());
                            String prefix="http://schemas.android.com/apk/res/";
                            if(ns!=null&&ns.startsWith(prefix)){String owner=ns.substring(prefix.length());if(!owner.isEmpty()&&!owner.equals(namespace)&&!owner.equals("android"))references.add(owner);}
                        }
                    }
                    if (layout && tag.equals("include")) {
                        String target = parser.getAttributeValue(null, "layout");
                        if (!NativeLayoutGraph.isThemeAttribute(target))
                            includes.add(NativeLayoutGraph.includeKey(namespace, target));
                    }
                    if (values && parser.getDepth() == 2 && tag.equals("item")
                        && "layout".equals(parser.getAttributeValue(null, "type"))) {
                        String alias = parser.getAttributeValue(null, "name");
                        if (alias == null || !alias.matches("[a-z_][a-z0-9_]*"))
                            throw new IOException("Invalid native layout alias name");
                        String expression = parser.nextText().trim();
                        String target;
                        try { target = NativeLayoutGraph.includeKey(namespace, expression); }
                        catch (IOException unsupported) { target = null; }
                        // Only aliases reachable from a layout can affect inflation.
                        graph.addAlias(namespace, alias, target);
                        if (target != null) {
                            String owner = target.substring(0, target.indexOf(':'));
                            if (!owner.isEmpty() && !owner.equals(namespace) && !owner.equals("android")) references.add(owner);
                        }
                    }
                }
                if(font&&fontCount==0)throw new IOException("Empty local font family");
            }catch(IOException error){throw error;}catch(Exception error){throw new IOException("Invalid resource XML: "+path,error);}
            if(layout)graph.add(namespace,name,count,includes);
        }
        return references;
    }
    private static void addWidgetProbes(Map<String,String> source,Map<String,byte[]> files)throws IOException{
        Map<String,byte[]> probes=new TreeMap<>();
        String empty="layout/"+LayoutArchivePlugin.WidgetKey.name(Collections.emptyMap())+".xml";
        if(files.containsKey(empty))throw new IOException("Reserved widget probe resource");
        probes.put(empty,"<View/>".getBytes(StandardCharsets.UTF_8));
        try{for(Map.Entry<String,String> file:source.entrySet())if(file.getKey().startsWith("layout/")||file.getKey().startsWith("layout-")){
            XmlPullParser parser=Xml.newPullParser();parser.setInput(new StringReader(file.getValue()));int event;
            while((event=parser.next())!=XmlPullParser.END_DOCUMENT){check();if(event!=XmlPullParser.START_TAG||!(VIEWS.contains(shortName(parser.getName()))||parser.getName().equals("include")))continue;
                Map<String,String> attrs=new TreeMap<>();for(int i=0;i<parser.getAttributeCount();i++){
                    String ns=parser.getAttributeNamespace(i),name=parser.getAttributeName(i);
                    if("http://schemas.android.com/apk/res/android".equals(ns)&&!name.equals("theme"))attrs.put("android:"+name,parser.getAttributeValue(i));
                    else if((ns==null||ns.isEmpty())&&name.equals("style"))attrs.put(name,parser.getAttributeValue(i));
                }
                addProbe(attrs, files, probes);
                String theme = parser.getAttributeValue("http://schemas.android.com/apk/res/android", "theme");
                if (theme != null) {
                    Map<String,String> themed = new TreeMap<>();
                    if (attrs.containsKey("style")) themed.put("style", attrs.get("style"));
                    themed.put("android:theme", theme);
                    addProbe(themed, files, probes);
                }
            }
        }}catch(org.xmlpull.v1.XmlPullParserException invalid){throw new IOException("Invalid widget probe XML",invalid);}
        int bytes=0;for(byte[] probe:probes.values())if((bytes+=probe.length)>1024*1024)throw new IOException("Widget probe byte limit");files.putAll(probes);
    }
    private static void addProbe(Map<String,String> attributes, Map<String,byte[]> files, Map<String,byte[]> probes) throws IOException {
        String path = "layout/" + LayoutArchivePlugin.WidgetKey.name(attributes) + ".xml";
        if (files.containsKey(path)) throw new IOException("Reserved widget probe resource");
        if (probes.containsKey(path)) return;
        StringBuilder text = new StringBuilder("<View xmlns:android=\"http://schemas.android.com/apk/res/android\"");
        for (Map.Entry<String,String> attr : attributes.entrySet()) {
            String value = attr.getValue().replace("&","&amp;").replace("<","&lt;").replace("\"","&quot;")
                .replace("\n","&#10;").replace("\r","&#13;").replace("\t","&#9;");
            text.append(' ').append(attr.getKey()).append("=\"").append(value).append('"');
        }
        probes.put(path, text.append("/>").toString().getBytes(StandardCharsets.UTF_8));
        if (probes.size()>256) throw new IOException("Widget probe limit");
    }
    private static String shortName(String name){return name.startsWith("android.webkit.")?name.substring(15):name.startsWith("android.gesture.")?name.substring(16):name.startsWith("android.widget.")?name.substring(15):name.startsWith("android.view.")?name.substring(13):name;}
    private static Set<String> names(String value){return new HashSet<>(Arrays.asList(value.split(" ")));}

    private static ArchiveContext openContext(Context application,File apk,String selectedTheme,Configuration profile)throws Exception{
            boolean localFonts;
            if(!apk.isFile()||apk.length()>4*1024*1024)throw new IOException("Invalid resource archive");try(ZipFile zip=new ZipFile(apk)){if(zip.stream().anyMatch(e->e.getName().endsWith(".dex"))||zip.getEntry("resources.arsc")==null||zip.getEntry("AndroidManifest.xml")==null)throw new IOException("Expected a resource-only APK");localFonts=zip.stream().anyMatch(e->e.getName().startsWith("res/font/")||e.getName().startsWith("res/font-"));}
            // This is the private APK emitted by compileSnapshot, not an installed application.
            // PackageArchiveInfo's temporary parser assets can break late WebView resource registration.
            Context base=application.getApplicationContext();ApplicationInfo app=new ApplicationInfo();
            app.packageName=PACKAGE;app.sourceDir=apk.getPath();app.publicSourceDir=apk.getPath();app.uid=Process.myUid();
            app.flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
            NativePackageArchives.Splits splits=NativePackageArchives.read(apk);
            if(splits.paths.length>0){app.splitSourceDirs=splits.paths;app.splitPublicSourceDirs=splits.paths.clone();}
            app.enabled=true;app.minSdkVersion=26;app.targetSdkVersion=34;app.dataDir=base.getApplicationInfo().dataDir;
            Resources resources;
            if(android.os.Build.VERSION.SDK_INT>=31)resources=base.getPackageManager().getResourcesForApplication(app,new Configuration(profile));
            else {Resources archive=base.getPackageManager().getResourcesForApplication(app);resources=new Resources(archive.getAssets(),base.getResources().getDisplayMetrics(),new Configuration(profile));}
            String resourcePackage=splits.mainNamespace.isEmpty()?validateManifest(resources,0):splits.mainNamespace;
            int root=resources.getIdentifier(ROOT,"layout",resourcePackage);
            if(root==0||!resourcePackage.equals(resources.getResourcePackageName(root))||!splits.mainNamespace.isEmpty()&&(root>>>24)!=0x7f)throw new IOException("Invalid resource preview package table");
            android.util.TypedValue origin=new android.util.TypedValue();resources.getValue(root,origin,true);
            if(origin.assetCookie<=0)throw new IOException("Missing private archive asset cookie");
            if(!resourcePackage.equals(validateManifest(resources,origin.assetCookie)))throw new IOException("Resource namespace/manifest mismatch");
            Set<String> owners=new LinkedHashSet<>(Arrays.asList("android",resourcePackage));
            for(Map.Entry<String,Integer> split:splits.namespaces.entrySet()){
                if(!owners.add(split.getKey()))throw new IOException("Duplicate native package owner");
                int splitRoot=resources.getIdentifier(ROOT,"layout",split.getKey());
                if(splitRoot==0||(splitRoot>>>24)!=split.getValue()||!split.getKey().equals(resources.getResourcePackageName(splitRoot)))throw new IOException("Native split table identity mismatch");
                android.util.TypedValue value=new android.util.TypedValue();resources.getValue(splitRoot,value,true);
                if(value.assetCookie<=0||!split.getKey().equals(validateManifest(resources,value.assetCookie)))throw new IOException("Native split namespace/manifest mismatch");
            }
            ArchiveContext context=new ArchiveContext(base,app,resources,localFonts||splits.localFonts,resourcePackage,owners);
            applyPreviewTheme(context, selectedTheme);
            return context;
    }
    private static void applyPreviewTheme(ArchiveContext context, String selectedTheme) throws IOException {
        int theme = android.R.style.Theme_Material_Light_NoActionBar;
        if (selectedTheme != null && !selectedTheme.isEmpty() && !selectedTheme.equals("@null")) {
            theme = ImageResources.identifier(context, selectedTheme, "style");
            if (theme == 0) throw new IOException("Unresolved native preview theme: " + selectedTheme);
        }
        context.setTheme(theme);
    }
    /** Validate our generated manifest with the platform binary XML reader, without package parsing. */
    private static String validateManifest(Resources resources,int cookie)throws Exception{
        int roots=0,applications=0,sdks=0,events=0,metadata=0;String namespace=PACKAGE;
        try(android.content.res.XmlResourceParser parser=resources.getAssets().openXmlResourceParser(cookie,"AndroidManifest.xml")){
            for(int event=parser.next();event!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT;event=parser.next()){
                if(++events>64)throw new IOException("Resource manifest event limit");
                if(event!=org.xmlpull.v1.XmlPullParser.START_TAG)continue;
                String tag=parser.getName(),android="http://schemas.android.com/apk/res/android";
                if(parser.getDepth()==1&&tag.equals("manifest")){roots++;if(!PACKAGE.equals(parser.getAttributeValue(null,"package")))throw new IOException("Unexpected resource manifest package");}
                else if(parser.getDepth()==2&&tag.equals("application")){applications++;if(parser.getAttributeBooleanValue(android,"hasCode",true)||parser.getAttributeValue(android,"name")!=null)throw new IOException("Resource manifest must not contain application code");}
                else if(parser.getDepth()==2&&tag.equals("uses-sdk")){sdks++;if(parser.getAttributeIntValue(android,"minSdkVersion",0)!=26||parser.getAttributeIntValue(android,"targetSdkVersion",0)!=34)throw new IOException("Unexpected resource manifest SDK");}
                else if(parser.getDepth()==3&&tag.equals("meta-data")){
                    if(++metadata>1||!NAMESPACE_META.equals(parser.getAttributeValue(android,"name")))throw new IOException("Unexpected resource namespace metadata");
                    namespace=parser.getAttributeValue(android,"value");if(namespace==null||namespace.isEmpty()||!com.termux.ide.plugin.api.ResourcePlugin.Namespace.valid(namespace))throw new IOException("Invalid resource namespace metadata");
                }
                else throw new IOException("Unexpected resource manifest component");
            }
        }
        if(roots!=1||applications!=1||sdks!=1)throw new IOException("Incomplete resource manifest");
        return namespace;
    }
    @Override public LayoutArchivePlugin.Images openImages(Context application,File apk,String theme,Configuration profile)throws IOException{
        try{return new ImageResources(openContext(application,apk,theme,profile));}
        catch(IOException error){throw error;}catch(Exception error){throw new IOException("Cannot open editable image archive",error);}
    }
    private static final class ImageResources implements LayoutArchivePlugin.ElementThemes {
        private ArchiveContext context;
        ImageResources(ArchiveContext context){this.context=context;}
        private ArchiveContext scoped(String[] overlays)throws IOException{
            if(context==null)throw new IOException("Editable resource archive is closed");
            if(overlays==null||overlays.length>16)throw new IOException("Native theme overlay limit");
            ArchiveContext result=new ArchiveContext(context.getBaseContext(),context.app,context.resources,context.localFonts,context.resourcePackage,context.owners);
            result.getTheme().setTo(context.getTheme());
            for(String reference:overlays){
                if(reference==null||reference.length()>256)throw new IOException("Invalid native theme reference");
                int id=identifier(result,reference,"style");if(id==0)throw new IOException("Missing native theme: "+reference);result.setTheme(id);
            }
            return result;
        }
        private static int identifier(ArchiveContext scope,String reference,String type)throws IOException{
            if(reference==null||reference.length()>512)throw new IOException("Native reference size limit");
            if(!reference.matches("[?@](?:[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*:)?"+type+"/[A-Za-z_][A-Za-z0-9_.]*"))throw new IOException("Invalid native resource reference");
            int colon=reference.indexOf(':');String owner=colon<0?scope.resourcePackage:reference.substring(1,colon);
            if(!scope.owners.contains(owner))throw new IOException("Unknown native resource package");
            return scope.resources.getIdentifier(reference.substring(reference.indexOf('/')+1),type,owner);
        }
        private static String reference(ArchiveContext scope,int id,String marker)throws IOException{
            if(id==0)return "@null";
            try{
                String name=scope.resources.getResourceName(id),pack=scope.resources.getResourcePackageName(id);
                if(!scope.owners.contains(pack))throw new IOException("Foreign native resource package");
                return marker+(pack.equals(scope.resourcePackage)?name.substring(name.indexOf(':')+1):name);
            }catch(android.content.res.Resources.NotFoundException missing){throw new IOException("Missing native resource identity",missing);}
        }
        @Override public synchronized String layoutReference(String reference) throws IOException {
            if (context == null) throw new IOException("Editable resource archive is closed");
            int id = identifier(context, reference, "layout");
            if (id == 0) return reference;
            return reference(context, layoutFile(context, id), "@");
        }
        @Override public synchronized String layoutReference(String[] overlays, String attribute) throws IOException {
            ArchiveContext scope = scoped(overlays);
            if (!NativeLayoutGraph.isThemeAttribute(attribute)) throw new IOException("Invalid layout theme attribute");
            if (!attribute.contains("/")) {
                int name = Math.max(0, attribute.indexOf(':')) + 1;
                attribute = attribute.substring(0, name) + "attr/" + attribute.substring(name);
            }
            int id = identifier(scope, attribute, "attr");
            return reference(scope, layoutFile(scope, includeLayout(scope, id)), "@");
        }
        @Override public synchronized boolean containsLayout(String root, String target, String theme) throws IOException {
            if (context == null) throw new IOException("Editable resource archive is closed");
            int start = identifier(context, root, "layout"), wanted = identifier(context, target, "layout");
            if (start == 0 || wanted == 0) return false;
            ArchiveContext scope = new ArchiveContext(context.getBaseContext(), context.app, context.resources,
                context.localFonts, context.resourcePackage, context.owners);
            applyPreviewTheme(scope, theme);
            InflationGraph graph = new InflationGraph(scope, wanted);
            try {
                graph.checkLayout(start, scope, false);
                return graph.matched;
            } catch (org.xmlpull.v1.XmlPullParserException | RuntimeException invalid) {
                throw new IOException("Cannot trace native preview layout", invalid);
            }
        }
        @Override public synchronized String elementTheme(String namespace, String[] overlays,
                                                          Map<String,String> attributes) throws IOException {
            ArchiveContext scope = scoped(overlays);
            if (attributes.isEmpty()) {
                int style = viewThemeId(scope, null);
                return style == 0 ? "" : reference(scope, style, "@");
            }
            try (XmlResourceParser parser = binaryAttributes(namespace, attributes)) {
                int style = viewThemeId(scope, parser);
                return style == 0 ? "" : reference(scope, style, "@");
            } catch (RuntimeException invalid) {
                throw new IOException("Cannot resolve native element theme", invalid);
            }
        }
        @Override public synchronized int widgetIdentifier(String[] overlays,Map<String,String> attributes)throws IOException{
            return widgetIdentifier("",overlays,attributes);
        }
        @Override public synchronized int widgetIdentifier(String namespace,String[] overlays,Map<String,String> attributes)throws IOException{
            ArchiveContext scope=scoped(overlays);
            try(android.content.res.XmlResourceParser parser=binaryAttributes(namespace,attributes)){
                TypedArray values=scope.obtainStyledAttributes(Xml.asAttributeSet(parser),new int[]{android.R.attr.id});
                try{
                    int id=values.getResourceId(0,View.NO_ID);
                    if(id!=View.NO_ID&&id!=0)checkIdentifier(scope,id);
                    return id;
                }finally{values.recycle();}
            }catch(RuntimeException invalid){throw new IOException("Cannot resolve native widget ID",invalid);}
        }
        @Override public synchronized int identifier(String reference)throws IOException{
            ArchiveContext scope=scoped(new String[0]);
            if(reference==null)throw new IOException("Missing native ID reference");
            if(reference.startsWith("@+"))reference="@"+reference.substring(2);
            int id=identifier(scope,reference,"id");
            if(id!=0)checkIdentifier(scope,id);
            return id;
        }
        private static void checkIdentifier(ArchiveContext scope,int id)throws IOException{
            try{
                String owner=scope.resources.getResourcePackageName(id);
                if(!scope.owners.contains(owner)||!scope.resources.getResourceTypeName(id).equals("id"))throw new IOException("Foreign or invalid native ID");
            }catch(Resources.NotFoundException invalid){throw new IOException("Invalid native ID",invalid);}
        }
        @Override public synchronized Context themedContext(String[] overlays)throws IOException{return scoped(overlays);}
        @Override public synchronized boolean ownsNamespace(String namespace){return context!=null&&context.owners.contains(namespace);}
        private android.content.res.XmlResourceParser binaryAttributes(String namespace,Map<String,String> attributes)throws IOException{
            if (context == null) throw new IOException("Editable resource archive is closed");
            String name=LayoutArchivePlugin.WidgetKey.name(attributes);
            String owner=namespace.isEmpty()?context.resourcePackage:namespace;
            if(!context.owners.contains(owner)||owner.equals("android"))throw new IOException("Unknown native widget package");
            int id=context.resources.getIdentifier(name,"layout",owner);
            if(id==0)throw new IOException("Refresh the native widget resource snapshot");
            android.content.res.XmlResourceParser parser=context.resources.getXml(id);
            try{int event;while((event=parser.next())!=XmlPullParser.START_TAG&&event!=XmlPullParser.END_DOCUMENT){}if(event!=XmlPullParser.START_TAG||!parser.getName().equals("View"))throw new IOException("Invalid widget binary attributes");return parser;}
            catch(Exception invalid){parser.close();throw new IOException("Cannot read native widget attributes",invalid);}
        }
        @Override public synchronized ViewGroup.LayoutParams parameters(ViewGroup parent,Map<String,String> attributes)throws IOException{
            return parameters("",parent,attributes);
        }
        @Override public synchronized ViewGroup.LayoutParams parameters(String namespace,ViewGroup parent,Map<String,String> attributes)throws IOException{
            if(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper())throw new IOException("Layout parameters require the UI thread");
            scoped(new String[0]);if(parent==null||parent.getResources()!=context.resources)throw new IOException("Layout parent belongs to another resource archive");
            try(android.content.res.XmlResourceParser parser=binaryAttributes(namespace,attributes)){AttributeSet attrs=Xml.asAttributeSet(parser);validateWidgetCounts(parent.getContext(),attrs);return parent.generateLayoutParams(attrs);}
            catch(RuntimeException invalid){throw new IOException("Cannot generate parent layout parameters",invalid);}
        }
        @Override public synchronized View widget(String[] overlays,String tag,Map<String,String> attributes)throws IOException{
            return widget("",overlays,tag,attributes);
        }
        @Override public synchronized View widget(String namespace,String[] overlays,String tag,Map<String,String> attributes)throws IOException{
            if(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper())throw new IOException("Widget constructors require the UI thread");
            if(!VIEWS.contains(tag))throw new IOException("Unsupported native widget");
            ArchiveContext scope=scoped(overlays);
            try(android.content.res.XmlResourceParser parser=binaryAttributes(namespace,attributes)){
                AttributeSet attrs=Xml.asAttributeSet(parser);validateWidgetCounts(scope,attrs);View view=com.termux.ide.designer.widgets.UpstreamWidgets.inflateNativeLeaf(scope,tag,attrs);
                if(view==null){String type=tag.equals("View")?"android.view.View":"android.widget."+tag;view=(View)Class.forName(type,false,View.class.getClassLoader()).getConstructor(Context.class,AttributeSet.class).newInstance(scope,attrs);}
                if(view instanceof TextView&&((TextView)view).getTextSize()>1024){com.termux.ide.designer.widgets.UpstreamWidgets.releaseTree(view);throw new IOException("Native preview text size limit");}
                disableInput(view);return view;
            }catch(IOException error){throw error;}catch(Exception error){throw new IOException("Cannot construct native widget "+tag,error);}
        }
        @Override public synchronized void textAppearance(TextView view,String[] overlays,String reference)throws IOException{
            if(view==null)throw new IOException("Missing text appearance target");
            ArchiveContext scope=scoped(overlays);int id=valueId(scope,reference,"style");if(id==0)throw new IOException("Missing text appearance");
            try{view.setTextAppearance(scope,id);}catch(RuntimeException invalid){throw new IOException("Cannot apply native text appearance",invalid);}
        }
        @Override public synchronized android.graphics.Typeface font(String[] overlays,String reference)throws IOException{
            ArchiveContext scope=scoped(overlays);int id=valueId(scope,reference,"font");if(id==0)throw new IOException("Missing native font");
            try{return scope.resources.getFont(id);}catch(RuntimeException invalid){throw new IOException("Cannot load native font",invalid);}
        }
        @Override public synchronized com.termux.ide.plugin.api.ResourcePlugin.Value attribute(String[] overlays,String reference)throws IOException{
            ArchiveContext scope=scoped(overlays);int id=identifier(scope,reference,"attr");if(id==0)return null;
            android.util.TypedValue value=new android.util.TypedValue();if(!scope.theme.resolveAttribute(id,value,true))return null;
            if(value.type==android.util.TypedValue.TYPE_NULL)return new com.termux.ide.plugin.api.ResourcePlugin.Value("@null",false);
            if(value.type==android.util.TypedValue.TYPE_ATTRIBUTE)return new com.termux.ide.plugin.api.ResourcePlugin.Value(reference(scope,value.data,"?"),false);
            if(value.type==android.util.TypedValue.TYPE_REFERENCE)return new com.termux.ide.plugin.api.ResourcePlugin.Value(reference(scope,value.resourceId!=0?value.resourceId:value.data,"@"),false);
            if(value.type==android.util.TypedValue.TYPE_STRING){
                if(value.resourceId!=0&&!scope.resources.getResourceTypeName(value.resourceId).equals("string"))return new com.termux.ide.plugin.api.ResourcePlugin.Value(reference(scope,value.resourceId,"@"),false);
                if(value.string==null)return null;String text=value.string.toString();if(text.length()>4096)throw new IOException("Native theme text limit");
                return new com.termux.ide.plugin.api.ResourcePlugin.Value(text,true);
            }
            CharSequence text=value.coerceToString();return text==null?null:new com.termux.ide.plugin.api.ResourcePlugin.Value(text.toString(),false);
        }
        private static int valueId(ArchiveContext scope,String reference,String type)throws IOException{
            if(reference.startsWith("?")){
                int attr=identifier(scope,reference,"attr");android.util.TypedValue value=new android.util.TypedValue();
                if(attr==0||!scope.theme.resolveAttribute(attr,value,true))throw new IOException("Missing native theme attribute");
                return value.resourceId;
            }
            return identifier(scope,reference,type);
        }
        @Override public synchronized android.content.res.ColorStateList color(String[] overlays,String reference)throws IOException{
            ArchiveContext scope=scoped(overlays);
            try{
                if(reference.startsWith("#"))return android.content.res.ColorStateList.valueOf(Color.parseColor(reference));
                if(reference.startsWith("?")){
                    int attr=identifier(scope,reference,"attr");android.util.TypedValue value=new android.util.TypedValue();
                    if(attr==0||!scope.theme.resolveAttribute(attr,value,true))throw new IOException("Missing native color attribute");
                    if(value.type>=android.util.TypedValue.TYPE_FIRST_COLOR_INT&&value.type<=android.util.TypedValue.TYPE_LAST_COLOR_INT)return android.content.res.ColorStateList.valueOf(value.data);
                }
                int id=valueId(scope,reference,"color");if(id==0)throw new IOException("Missing native color");return scope.resources.getColorStateList(id,scope.theme);
            }catch(RuntimeException invalid){throw new IOException("Cannot load native color",invalid);}
        }
        @Override public synchronized android.graphics.drawable.Drawable drawable(String[] overlays,String reference)throws IOException{
            ArchiveContext scope=scoped(overlays);
            try{
                if(reference.equals("@null"))return null;
                if(reference.startsWith("#"))return new android.graphics.drawable.ColorDrawable(Color.parseColor(reference));
                if(reference.startsWith("?")){
                    int attr=identifier(scope,reference,"attr");android.util.TypedValue value=new android.util.TypedValue();
                    if(attr==0||!scope.theme.resolveAttribute(attr,value,true))throw new IOException("Missing native drawable attribute");
                    if(value.type>=android.util.TypedValue.TYPE_FIRST_COLOR_INT&&value.type<=android.util.TypedValue.TYPE_LAST_COLOR_INT)return new android.graphics.drawable.ColorDrawable(value.data);
                }
                String type=reference.contains("mipmap/")?"mipmap":reference.contains("color/")?"color":"drawable";
                int id=valueId(scope,reference,type);if(id==0)throw new IOException("Missing native themed image");return scope.resources.getDrawable(id,scope.theme).mutate();
            }catch(RuntimeException invalid){throw new IOException("Cannot load native themed image",invalid);}
        }
        @Override public synchronized android.graphics.drawable.Drawable drawable(String reference)throws IOException{
            if(context==null)throw new IOException("Editable image archive is closed");
            String type=reference!=null&&reference.contains("mipmap/")?"mipmap":"drawable";int id=identifier(context,reference,type);if(id==0)throw new IOException("Image missing from archive: "+reference);
            try{return context.getResources().getDrawable(id,context.getTheme()).mutate();}
            catch(RuntimeException error){throw new IOException("Cannot load archived image: "+reference,error);}
        }
        @Override public synchronized String[] stringArray(String reference)throws IOException{
            if(context==null)throw new IOException("Editable resource archive is closed");
            int id=identifier(context,reference,"array");
            if(id==0)throw new IOException("Array missing from archive: "+reference);
            try{
                String[] values=context.getResources().getStringArray(id);if(values.length>64)throw new IOException("Array entry limit");
                int total=0;for(String value:values)if(value==null||value.length()>256||(total+=value.length())>8192)throw new IOException("Array text limit");
                return values;
            }catch(Resources.NotFoundException error){throw new IOException("Cannot load archived string array",error);}
        }
        @Override public synchronized void close(){context=null;}
    }

    private static void validateWidgetCounts(Context c,AttributeSet attrs){
        int[] bounded={android.R.attr.rowCount,android.R.attr.columnCount,android.R.attr.layout_row,android.R.attr.layout_column,android.R.attr.layout_rowSpan,android.R.attr.layout_columnSpan,android.R.attr.numStars};
        Arrays.sort(bounded); // Android's native style lookup requires ascending attribute IDs.
        TypedArray numbers=c.obtainStyledAttributes(attrs,bounded);try{for(int i=0;i<bounded.length;i++)if(numbers.hasValue(i)){int value=numbers.getInt(i,0);if(value<0||value>128)throw new android.view.InflateException("Native preview grid/rating count limit");}}finally{numbers.recycle();}
    }
    private static int includeLayout(Context scope, int id) {
        TypedValue target = new TypedValue();
        return id != 0 && scope.getTheme().resolveAttribute(id, target, true) ? target.resourceId : id;
    }

    private static int layoutFile(ArchiveContext archive, int id) throws IOException {
        Resources resources = archive.resources;
        try {
            if (!privateLayout(archive, id)) throw new IOException("Native include requires a private layout resource");
            TypedValue value = new TypedValue();
            resources.getValue(id, value, true);
            if (value.type != TypedValue.TYPE_STRING || !privateLayout(archive, value.resourceId))
                throw new IOException("Native layout reference does not select a private XML file");
            return value.resourceId;
        } catch (Resources.NotFoundException missing) {
            throw new IOException("Missing native layout reference", missing);
        }
    }

    private static boolean privateLayout(ArchiveContext archive, int id) {
        return id != 0 && (id >>> 24) != 0x01
            && archive.owners.contains(archive.resources.getResourcePackageName(id))
            && "layout".equals(archive.resources.getResourceTypeName(id));
    }

    /** Walk the active binary XML with the same theme scopes as Android's LayoutInflater. */
    private static final class InflationGraph {
        private final ArchiveContext archive;
        private final int target;
        private final Set<Integer> active = new HashSet<>();
        private int nodes;
        private boolean matched;

        InflationGraph(ArchiveContext archive, int target) {
            this.archive = archive;
            this.target = target;
        }

        void checkLayout(int id, Context inherited, boolean ignoreRootTheme)
            throws IOException, org.xmlpull.v1.XmlPullParserException {
            check();
            int file = layoutFile(archive, id);
            if (file == target) matched = true;
            if (active.size() > 32 || !active.add(file))
                throw new IOException("Native preview include cycle/depth limit: " + archive.resources.getResourceName(file));
            try (XmlResourceParser parser = archive.resources.getLayout(id)) {
                Context[] scopes = new Context[41];
                scopes[0] = inherited;
                int skipDepth = 0;
                for (int event = parser.next(); event != XmlPullParser.END_DOCUMENT; event = parser.next()) {
                    int depth = parser.getDepth();
                    if (skipDepth != 0) {
                        if (event == XmlPullParser.END_TAG && depth == skipDepth) skipDepth = 0;
                        continue;
                    }
                    if (event != XmlPullParser.START_TAG) continue;
                    if (depth >= scopes.length || ++nodes > 512) throw new IOException("Expanded native preview node/depth limit");
                    String tag = parser.getName();
                    Context parent = scopes[depth - 1];
                    if ("merge".equals(tag) && depth == 1) {
                        scopes[depth] = parent;
                    } else if ("include".equals(tag) && depth > 1) {
                        Context scope = viewTheme(parent, parser);
                        int target = parser.getAttributeResourceValue(null, "layout", 0);
                        if (target == 0) {
                            String raw = parser.getAttributeValue(null, "layout");
                            if (raw != null && raw.length() > 1)
                                target = archive.resources.getIdentifier(raw.substring(1), "attr", scope.getPackageName());
                        }
                        checkLayout(includeLayout(scope, target), scope, scope != parent);
                        skipDepth = depth;
                    } else {
                        if (!VIEWS.contains(shortName(tag))) throw new IOException("Unsupported native preview View: " + tag);
                        scopes[depth] = depth == 1 && ignoreRootTheme ? parent : viewTheme(parent, parser);
                    }
                }
            } finally {
                active.remove(file);
            }
        }

        private static Context viewTheme(Context parent, AttributeSet attrs) {
            int style = viewThemeId(parent, attrs);
            return style == 0 ? parent : new ContextThemeWrapper(parent, style);
        }
    }

    private static int viewThemeId(Context parent, AttributeSet attrs) {
        TypedArray values = parent.obtainStyledAttributes(attrs, new int[]{android.R.attr.theme});
        try {
            return values.getResourceId(0, 0);
        } finally {
            values.recycle();
        }
    }

    @Override public View inflate(Context application,File apk,String selectedTheme,Configuration profile)throws IOException{
        List<View> created=new ArrayList<>();
        try{
            ArchiveContext context=openContext(application,apk,selectedTheme,profile);Resources resources=context.getResources();
            int root = resources.getIdentifier(ROOT, "layout", context.resourcePackage);
            new InflationGraph(context, 0).checkLayout(root, context, false);
            LayoutInflater inflater=LayoutInflater.from(context);inflater.setFilter(type->type.getClassLoader()==View.class.getClassLoader()&&VIEWS.contains(shortName(type.getName())));
            inflater.setFactory2(new LayoutInflater.Factory2(){
                @Override public View onCreateView(String name,Context c,AttributeSet attrs){return onCreateView(null,name,c,attrs);}
                @Override public View onCreateView(View parent,String name,Context c,AttributeSet attrs){
                    String tag=shortName(name);if(!VIEWS.contains(tag))throw new android.view.InflateException("Unsupported native preview View");
                    validateWidgetCounts(c,attrs);
                    try{
                        String type=tag.equals("View")?"android.view.View":"android.widget."+tag;
                        View view=com.termux.ide.designer.widgets.UpstreamWidgets.inflateNativeLeaf(c,tag,attrs);
                        if(view==null)view=(View)Class.forName(type,false,View.class.getClassLoader()).getConstructor(Context.class,AttributeSet.class).newInstance(c,attrs);
                        created.add(view);
                        if(view instanceof TextView&&((TextView)view).getTextSize()>1024)throw new android.view.InflateException("Native preview text size limit");return view;
                    }catch(ReflectiveOperationException error){throw new android.view.InflateException("Cannot create SDK View "+tag,error);}
                }
            });
            FrameLayout frame=new FrameLayout(context);frame.setLayoutDirection(profile.getLayoutDirection());
            frame.setBackgroundColor(Color.WHITE);inflater.inflate(root,frame,true);disableInput(frame);return frame;
        }catch(Exception|LinkageError error){
            for(View view:created)try{com.termux.ide.designer.widgets.UpstreamWidgets.releaseTree(view);}catch(RuntimeException cleanup){error.addSuppressed(cleanup);}
            if(error instanceof IOException)throw (IOException)error;
            throw new IOException("Cannot inflate native resource preview",error);
        }
    }
    private static void disableInput(View view){view.setSaveEnabled(false);view.setSaveFromParentEnabled(false);view.setFocusable(false);view.setFocusableInTouchMode(false);view.setClickable(false);view.setLongClickable(false);if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;group.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);for(int i=0;i<group.getChildCount();i++)disableInput(group.getChildAt(i));}}
    private static final class ArchiveContext extends ContextWrapper{
        private final String resourcePackage;private final Set<String> owners;private final ApplicationInfo app;private final Resources resources;private final Resources.Theme theme;private final boolean localFonts;private LayoutInflater inflater;
        ArchiveContext(Context base,ApplicationInfo app,Resources resources,boolean localFonts,String resourcePackage,Set<String> owners){super(base);this.resourcePackage=resourcePackage;this.owners=Collections.unmodifiableSet(new LinkedHashSet<>(owners));this.app=app;this.resources=resources;this.localFonts=localFonts;theme=resources.newTheme();}
        @Override public Resources getResources(){return resources;}
        @Override public AssetManager getAssets(){return resources.getAssets();}
        @Override public Resources.Theme getTheme(){return theme;}
        @Override public void setTheme(int id){theme.applyStyle(id,true);}
        @Override public String getPackageName(){return PACKAGE;}
        @Override public ApplicationInfo getApplicationInfo(){return app;}
        @Override public ClassLoader getClassLoader(){return View.class.getClassLoader();}
        @Override public Context getApplicationContext(){return this;}
        // TextView skips getFont() in restricted contexts. Only validated local-font
        // archives enable it; compile-time provider/active-attribute guards remain,
        // and the inflater still uses only boot classes and whitelisted SDK views.
        @Override public boolean isRestricted(){return !localFonts;}
        @Override public Object getSystemService(String name){if(LAYOUT_INFLATER_SERVICE.equals(name)){if(inflater==null){inflater=LayoutInflater.from(getBaseContext()).cloneInContext(this);inflater.setFilter(type->type.getClassLoader()==View.class.getClassLoader()&&VIEWS.contains(shortName(type.getName())));}return inflater;}return super.getSystemService(name);}
    }
}
