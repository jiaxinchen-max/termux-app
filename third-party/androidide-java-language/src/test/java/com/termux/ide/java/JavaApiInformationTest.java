package com.termux.ide.java;
import com.itsaky.androidide.javac.config.JavacConfigProvider;
import com.google.gson.Gson;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import jdkx.lang.model.element.*;
import jdkx.tools.*;
import openjdk.source.util.*;
import openjdk.tools.javac.api.JavacTool;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
public class JavaApiInformationTest {
 @Rule public TemporaryFolder temporary=new TemporaryFolder();
 private static final String SOURCE="package android.view; public class Api<T extends Number> { public int field; public void move(int x){} public void move(int[] values,String[][] names){} public <U extends Number> U generic(U u){return u;} public void many(Inner... entries){} public static class Inner { public int nested(){return 1;} } public class Member { public Member(int n){} } }";
 private static final String XML="<api version='3'><class name='android/view/Api' since='3' deprecated='28'><field name='field'/><method name='move(I)V' since='4' removed='31'/><method name='move([I[[Ljava/lang/String;)V' since='19' deprecated='30'/><method name='generic(Ljava/lang/Number;)Ljava/lang/Number;' since='21' deprecated='20'/><method name='many([Landroid/view/Api$Inner;)V' since='22'/></class><class name='android/view/Api$Inner' since='23'><method name='nested()I'/></class><class name='android/view/Api$Member' since='24'><method name='&lt;init>(Landroid/view/Api;I)V' since='29'/></class></api>";
 private File binary()throws Exception {
  File root=temporary.newFolder(),input=new File(root,"src/android/view/Api.java"),out=new File(root,"classes");assertTrue(input.getParentFile().mkdirs());assertTrue(out.mkdir());Files.writeString(input.toPath(),SOURCE);
  assertEquals(0,javax.tools.ToolProvider.getSystemJavaCompiler().run(null,null,null,"-proc:none","-d",out.getPath(),input.getPath()));
  File jar=new File(root,"android.jar");try(JarOutputStream zip=new JarOutputStream(new FileOutputStream(jar));java.util.stream.Stream<Path> paths=Files.walk(out.toPath())){for(Path path:(Iterable<Path>)paths.filter(Files::isRegularFile)::iterator){zip.putNextEntry(new JarEntry(out.toPath().relativize(path).toString()));zip.write(Files.readAllBytes(path));zip.closeEntry();}}
  api(jar,XML);return jar;
 }
 private void api(File jar,String xml)throws Exception{File f=new File(jar.getParentFile(),"data/api-versions.xml");f.getParentFile().mkdirs();Files.writeString(f.toPath(),xml);}
 private final class Context implements AutoCloseable {
  final StandardJavaFileManager files;final JavacTask task;final Trees trees;
  Context(List<File> jars,boolean override)throws Exception{
   JavacConfigProvider.enableModules();JavacTool tool=JavacTool.create();files=tool.getStandardFileManager(null,Locale.ROOT,java.nio.charset.StandardCharsets.UTF_8);files.setLocation(StandardLocation.CLASS_PATH,jars);
   File dir=temporary.newFolder(),source=new File(dir,"Use.java");Files.writeString(source.toPath(),"class Use extends android.view.Api<Integer> { void local(){} }");List<File> inputs=new ArrayList<>(List.of(source));
   if(override){File local=new File(dir,"android/view/Api.java");local.getParentFile().mkdirs();Files.writeString(local.toPath(),SOURCE);inputs.add(local);}
   task=(JavacTask)tool.getTask(new StringWriter(),files,null,List.of("-proc:none","-source","17"),null,files.getJavaFileObjectsFromFiles(inputs));task.parse();task.analyze();trees=Trees.instance(task);
  }
  TypeElement type(String name){return task.getElements().getTypeElement(name);}
  Element member(String name,String id){for(Element e:task.getElements().getAllMembers(type(name)))if(e instanceof ExecutableElement&&id.equals(JavaApiInformation.methodIdentifier((ExecutableElement)e,task)))return e;throw new AssertionError(id);}
  public void close()throws Exception{files.close();}
 }
 @Test public void realCompilerDescriptorsCoverArraysErasureNestedAndInnerConstructors()throws Exception {
  File jar=binary();try(Context c=new Context(List.of(jar),false);JavaApiInformation info=new JavaApiInformation(c.task,c.trees,List.of(jar))){
   Element array=c.member("Use","move([I[[Ljava/lang/String;)");JavaApiInformation.Api api=info.info(array,"METHOD");assertEquals(19,api.since);assertEquals(28,api.deprecated);
   api=info.info(c.member("Use","move(I)"),"METHOD");assertEquals(4,api.since);assertEquals(31,api.removed);
   api=info.info(c.member("Use","generic(Ljava/lang/Number;)"),"METHOD");assertEquals(21,api.since);assertEquals(20,api.deprecated);
   assertEquals(22,info.info(c.member("Use","many([Landroid/view/Api$Inner;)"),"METHOD").since);
   assertEquals(23,info.info(c.type("android.view.Api.Inner"),"CLASS").since);assertEquals(23,info.info(c.member("android.view.Api.Inner","nested()"),"METHOD").since);
   assertEquals(29,info.info(c.member("android.view.Api.Member","<init>(Landroid/view/Api;I)"),"CONSTRUCTOR").since);
   Element field=c.type("android.view.Api").getEnclosedElements().stream().filter(e->e.getSimpleName().contentEquals("field")).findFirst().orElseThrow();assertEquals(3,info.info(field,"FIELD").since);
  }
 }
 @Test public void sameNameOtherBinaryAndProjectSourceCannotBorrowPlatformApi()throws Exception {
  File selected=binary(),other=binary();api(other,XML.replace("since='3'","since='99'"));
  try(Context c=new Context(List.of(selected,other),false);JavaApiInformation info=new JavaApiInformation(c.task,c.trees,List.of(other))){assertNull(info.info(c.type("android.view.Api"),"CLASS"));}
  try(Context c=new Context(List.of(selected),true);JavaApiInformation info=new JavaApiInformation(c.task,c.trees,List.of(selected))){assertNull(info.info(c.type("android.view.Api"),"CLASS"));}
 }
 @Test public void absentMalformedAndCancelledApiKeepSemanticResultsIndependent()throws Exception {
  File jar=binary();for(String xml:List.of("", "<broken>","<!DOCTYPE api SYSTEM 'file:///not-allowed'><api version='3'/>")){
   api(jar,xml);try(Context c=new Context(List.of(jar),false);JavaApiInformation info=new JavaApiInformation(c.task,c.trees,List.of(jar))){assertNotNull(c.type("android.view.Api"));assertNull(info.info(c.type("android.view.Api"),"CLASS"));assertNull(info.info(c.member("Use","move(I)"),"METHOD"));}
  }
  api(jar,XML);try(Context c=new Context(List.of(jar),false);JavaApiInformation info=new JavaApiInformation(c.task,c.trees,List.of(jar))){Element type=c.type("android.view.Api");Thread.currentThread().interrupt();try{info.info(type,"CLASS");fail();}catch(InterruptedIOException expected){}finally{Thread.interrupted();}}
 }
 @Test public void responseContainsOnlyKindApiAndExistingEditFields()throws Exception {
  File jar=binary();try(Context c=new Context(List.of(jar),false);JavaApiInformation info=new JavaApiInformation(c.task,c.trees,List.of(jar))){Element symbol=c.member("Use","move(I)");JavaAnalysis.Item item=new JavaAnalysis.Item("move","(int)void","METHOD").withSymbol(symbol);item.api=info.info(symbol,"METHOD");com.google.gson.JsonObject json=new Gson().toJsonTree(item).getAsJsonObject();assertEquals("METHOD",json.get("kind").getAsString());assertEquals(4,json.getAsJsonObject("api").get("since").getAsInt());assertFalse(json.has("symbol"));assertFalse(json.has("classfile"));assertNull(info.info(symbol,"STATIC_IMPORT"));}
 }
}
