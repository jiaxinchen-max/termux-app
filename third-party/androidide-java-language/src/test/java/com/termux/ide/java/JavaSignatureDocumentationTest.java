package com.termux.ide.java;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
public class JavaSignatureDocumentationTest {
 @Rule public TemporaryFolder temporary=new TemporaryFolder();
 private List<JavaAnalysis.Signature> signatures(String text,String... peers)throws Exception{
  File root=temporary.newFolder(),file=new File(root,"Demo.java");List<JavaAnalysis.Input> sources=new ArrayList<>();sources.add(new JavaAnalysis.Input(file,text.replace("¦","")));
  for(int i=0;i<peers.length;i++)sources.add(new JavaAnalysis.Input(new File(root,"Peer"+i+".java"),peers[i]));
  try(JavaAnalysis analysis=new JavaAnalysis(sources,Collections.emptyList(),Collections.emptyList(),"17",false)){return analysis.signatures(file,text.indexOf('¦'));}
 }
 @Test public void firstSentenceUsesOriginalCodeTagsAndSourceParameterNames()throws Exception{
  JavaAnalysis.Signature s=signatures("class Demo {/** Keeps {@code value} safely. Omit the second sentence. */ void call(String value){} void run(){call(¦\"x\");}} ").get(0);
  assertEquals("call(java.lang.String)void",s.label);assertEquals(Collections.singletonList("value"),s.parameterNames);assertTrue(s.documentation,s.documentation.contains("`value`"));assertFalse(s.documentation,s.documentation.contains("Omit"));
 }
 @Test public void otherUnsavedSourceAndOverloadsKeepDocumentationSeparate()throws Exception{
  List<JavaAnalysis.Signature> values=signatures("class Demo {void run(){new Peer0().call(¦42);}}","class Peer0 {/** Integer overload. */ void call(int number){} /** String overload. */ void call(String text){} }");assertEquals(2,values.size());
  for(JavaAnalysis.Signature s:values)if(s.label.contains("(int)")){assertEquals(Collections.singletonList("number"),s.parameterNames);assertTrue(s.documentation.contains("Integer"));}else{assertEquals(Collections.singletonList("text"),s.parameterNames);assertTrue(s.documentation.contains("String"));}
 }
 @Test public void constructorsAndVarargsHaveSourceNamesWithoutChangingTypes()throws Exception{
  JavaAnalysis.Signature s=signatures("class Demo {/** Create a demo. */ Demo(String... names){} void run(){new Demo(¦\"x\");}} ").get(0);assertEquals(Collections.singletonList("names"),s.parameterNames);assertEquals(Collections.singletonList("java.lang.String..."),s.parameters);assertTrue(s.documentation.contains("Create"));
 }
 @Test(timeout=3000) public void strayClosingBraceAndDeepTagsCannotHangConverter()throws Exception{
  for(String doc:Arrays.asList("Literal } brace.",String.join("",Collections.nCopies(40,"{"))+"nested"+String.join("",Collections.nCopies(40,"}"))+".")){
   JavaAnalysis.Signature s=signatures("class Demo {/** "+doc+" */ void call(int value){} void run(){call(¦1);}} ").get(0);assertNotNull(s.documentation);assertEquals(Collections.singletonList("value"),s.parameterNames);
  }
 }
 @Test public void oversizedOrMissingDocumentationKeepsNamesAndSignatures()throws Exception{
  JavaAnalysis.Signature large=signatures("class Demo {/** "+String.join("",Collections.nCopies(5000,"x"))+". */ void call(int value){} void run(){call(¦1);}} ").get(0);assertNull(large.documentation);assertEquals(Collections.singletonList("value"),large.parameterNames);
  JavaAnalysis.Signature binary=signatures("class Demo {void run(){Math.max(¦1,2);}}").stream().filter(s->s.label.startsWith("max(int,int)")).findFirst().get();assertNull(binary.documentation);assertNull(binary.parameterNames);
 }
 @Test public void originalHtmlConversionRunsAndCancellationRemainsObservable()throws Exception{
  JavaAnalysis.Signature s=signatures("class Demo {/** A <b>bold</b> value. */ void call(int value){} void run(){call(¦1);}} ").get(0);assertNotNull(s.documentation);assertFalse(s.documentation.contains("<b>"));
  Thread.currentThread().interrupt();try{JavaSignatureDocs.read(null,null);fail();}catch(InterruptedIOException expected){}finally{Thread.interrupted();}
 }
 private File binary(String source)throws Exception{
  File root=temporary.newFolder(),input=new File(root,"Api.java"),output=new File(root,"classes");assertTrue(output.mkdir());java.nio.file.Files.writeString(input.toPath(),source);
  assertEquals(0,javax.tools.ToolProvider.getSystemJavaCompiler().run(null,null,null,"-proc:none","-d",output.getPath(),input.getPath()));File jar=new File(root,"api.jar");
  try(java.util.jar.JarOutputStream zip=new java.util.jar.JarOutputStream(new FileOutputStream(jar));java.util.stream.Stream<java.nio.file.Path> files=java.nio.file.Files.walk(output.toPath())){
   for(java.nio.file.Path file:(Iterable<java.nio.file.Path>)files.filter(java.nio.file.Files::isRegularFile)::iterator){zip.putNextEntry(new java.util.jar.JarEntry(output.toPath().relativize(file).toString()));zip.write(java.nio.file.Files.readAllBytes(file));zip.closeEntry();}
  }return jar;
 }
 private File sources(String text)throws Exception{File file=temporary.newFile();try(java.util.zip.ZipOutputStream zip=new java.util.zip.ZipOutputStream(new FileOutputStream(file))){zip.putNextEntry(new java.util.zip.ZipEntry("dep/Api.java"));zip.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));zip.closeEntry();}return file;}
 private List<JavaAnalysis.Signature> binarySignatures(List<File> binaries,List<JavaSourceNavigation.Attachment> attachments,String marked)throws Exception{
  File file=new File(temporary.newFolder(),"Demo.java");try(JavaAnalysis analysis=new JavaAnalysis(List.of(new JavaAnalysis.Input(file,marked.replace("¦",""))),binaries,List.of(),"17",false)){return analysis.signatures(file,marked.indexOf('¦'),attachments);}
 }
 @Test public void binaryAttachmentsSupplyExactOverloadNamesDocsAndVarargs()throws Exception{
  String api="package dep; public class Api<T extends Number>{/** Integer overload. */ public int value(int number){return number;} /** String overload. */ public String value(String text){return text;} /** Many values. */ public void many(String... names){} /** Generic value. */ public T generic(T argument){return argument;} }";
  File jar=binary(api),source=sources(api);List<JavaSourceNavigation.Attachment> attached=List.of(new JavaSourceNavigation.Attachment(jar,source));
  List<JavaAnalysis.Signature> values=binarySignatures(List.of(jar),attached,"class Demo {void run(){new dep.Api<Integer>().value(¦1);}}");assertEquals(2,values.size());
  for(JavaAnalysis.Signature value:values)if(value.label.contains("(int)")){assertTrue(value.documentation.contains("Integer"));assertEquals(List.of("number"),value.parameterNames);}else{assertTrue(value.documentation.contains("String"));assertEquals(List.of("text"),value.parameterNames);}
  JavaAnalysis.Signature many=binarySignatures(List.of(jar),attached,"class Demo {void run(){new dep.Api<Integer>().many(¦\"a\");}}").get(0);assertEquals(List.of("names"),many.parameterNames);assertEquals(List.of("java.lang.String..."),many.parameters);
  JavaAnalysis.Signature generic=binarySignatures(List.of(jar),attached,"class Demo {void run(){new dep.Api<Integer>().generic(¦1);}}").get(0);assertEquals(List.of("argument"),generic.parameterNames);assertEquals(List.of("java.lang.Integer"),generic.parameters);
 }
 @Test public void mismatchingSourceVersionNeverBorrowsOtherOverloadMetadata()throws Exception{
  String api="package dep; public class Api {public int value(int number){return number;} public String value(String text){return text;}}";File jar=binary(api),source=sources("package dep; public class Api {/** Wrong string overload. */ public String value(String other){return other;}}");
  List<JavaAnalysis.Signature> values=binarySignatures(List.of(jar),List.of(new JavaSourceNavigation.Attachment(jar,source)),"class Demo {void run(){new dep.Api().value(¦1);}}");
  for(JavaAnalysis.Signature value:values)if(value.label.contains("(int)")){assertNull(value.documentation);assertNull(value.parameterNames);}else assertEquals(List.of("other"),value.parameterNames);
 }
 @Test public void wrongBinaryOrMalformedArchiveKeepsSignaturesWithoutBorrowingDocs()throws Exception{
  String api="package dep; public class Api {/** Bound owner. */ public int value(int real){return real;}}";File jar=binary(api),other=binary(api),source=sources(api),broken=temporary.newFile();String text="class Demo {void run(){new dep.Api().value(¦1);}}";
  for(List<JavaSourceNavigation.Attachment> attached:List.of(List.of(new JavaSourceNavigation.Attachment(other,source)),List.of(new JavaSourceNavigation.Attachment(jar,broken)))){
   JavaAnalysis.Signature value=binarySignatures(List.of(jar),attached,text).get(0);assertNull(value.documentation);assertNull(value.parameterNames);assertEquals("value(int)int",value.label);
  }
 }
 @Test public void multipleMethodsInOneAttachmentReuseOnlyClosedMetadata()throws Exception{
  String api="package dep; public class Api {/** One. */ public void one(int n){} /** Two. */ public void two(String text){}}";File jar=binary(api),source=sources(api);java.util.Map<String,java.util.Map<String,JavaSignatureDocs.Info>> cache=new java.util.HashMap<>();
  File file=new File(temporary.newFolder(),"Demo.java");String marked="class Demo {void run(){new dep.Api().one(¦1);}}";
  try(JavaAnalysis analysis=new JavaAnalysis(List.of(new JavaAnalysis.Input(file,marked.replace("¦",""))),List.of(jar),List.of(),"17",false)){
   java.lang.reflect.Field f=JavaAnalysis.class.getDeclaredField("task");f.setAccessible(true);openjdk.source.util.JavacTask task=(openjdk.source.util.JavacTask)f.get(analysis);jdkx.lang.model.element.TypeElement owner=task.getElements().getTypeElement("dep.Api");
   List<JavaSourceNavigation.Attachment> attached=List.of(new JavaSourceNavigation.Attachment(jar,source));
   for(jdkx.lang.model.element.Element element:owner.getEnclosedElements())if(element.getKind()==jdkx.lang.model.element.ElementKind.METHOD)assertNotNull(JavaSourceNavigation.signatureInfo(element,task,attached,List.of(jar),List.of(),"17",false,cache));
   assertEquals(1,cache.size());for(java.util.Map<String,JavaSignatureDocs.Info> metadata:cache.values())for(Object value:metadata.values())assertTrue(value instanceof JavaSignatureDocs.Info);
  }
 }

}
