package com.termux.ide.java;
import java.io.*;import java.util.*;import org.junit.*;import org.junit.rules.TemporaryFolder;import static org.junit.Assert.*;
public class JavaAutoImportsTest {
 @Rule public TemporaryFolder temporary=new TemporaryFolder();
 private File file;private JavaAnalysis engine(String text,String... peers)throws Exception{
  File dir=temporary.newFolder();file=new File(dir,"Demo.java");List<JavaAnalysis.Input> inputs=new ArrayList<>();inputs.add(new JavaAnalysis.Input(file,text));
  for(int i=0;i<peers.length;i++)inputs.add(new JavaAnalysis.Input(new File(dir,i==0?"Q.java":"Peer"+i+".java"),peers[i]));
  return new JavaAnalysis(inputs,Collections.emptyList(),Collections.emptyList(),"17",false);
 }
 private Map<String,String> choose(JavaAnalysis c)throws Exception{Map<String,String> result=new LinkedHashMap<>();for(JavaAnalysis.ImportGroup g:c.autoImports(file))result.put(g.name,g.choices.contains("java.util."+g.name)?"java.util."+g.name:g.choices.get(0));return result;}
 @Test public void collectsAllNamesDeduplicatesAndKeepsAmbiguousDates()throws Exception{
  try(JavaAnalysis c=engine("class Demo {Date first; List<Q> all; Q last;}","package draft; public class Q {}")){
   List<JavaAnalysis.ImportGroup> groups=c.autoImports(file);assertEquals(3,groups.size());JavaAnalysis.ImportGroup date=groups.stream().filter(g->g.name.equals("Date")).findFirst().get();assertTrue(date.choices.containsAll(Arrays.asList("java.util.Date","java.sql.Date")));
   String after=c.applyAutoImports(file,choose(c));assertTrue(after.contains("import java.util.Date;"));assertTrue(after.contains("import java.util.List;"));assertTrue(after.contains("import draft.Q;"));assertEquals(after.indexOf("import draft.Q;"),after.lastIndexOf("import draft.Q;"));
  }
 }
 @Test public void preservesLicensePackageJavaDocCrLfAndBody()throws Exception{
  String text="/* license */\r\npackage app; // note\r\n/** doc */\r\nclass Demo {List<Date> values;}\r\n";
  try(JavaAnalysis c=engine(text)){String after=c.applyAutoImports(file,choose(c));assertTrue(after.startsWith("/* license */\r\npackage app;"));assertTrue(after.endsWith("/** doc */\r\nclass Demo {List<Date> values;}\r\n"));assertFalse(after.replace("\r\n","").contains("\n"));}
 }
 @Test public void keepsExistingImportAndUnrelatedErrors()throws Exception{
  String text="import java.util.List;\nclass Demo {List<Date> values; Unknown value;}";
  try(JavaAnalysis c=engine(text)){Map<String,String> selected=choose(c);assertEquals(Collections.singleton("Date"),selected.keySet());String after=c.applyAutoImports(file,selected);assertEquals(after.indexOf("import java.util.List;"),after.lastIndexOf("import java.util.List;"));assertTrue(after.contains("Unknown value"));}
 }
 @Test public void rejectsMissingUnknownAndUnavailableChoices()throws Exception{
  try(JavaAnalysis c=engine("class Demo {List<Date> values;}")){Map<String,String> selected=choose(c);Map<String,String> bad=new LinkedHashMap<>(selected);bad.remove("Date");assertThrows(IOException.class,()->c.applyAutoImports(file,bad));bad.put("Date","no.such.Date");assertThrows(IOException.class,()->c.applyAutoImports(file,bad));bad.clear();bad.putAll(selected);bad.put("Unknown","java.util.Map");assertThrows(IOException.class,()->c.applyAutoImports(file,bad));}
 }
 @Test public void ignoresPrivateTypesAndAlreadyImportedNames()throws Exception{
  try(JavaAnalysis c=engine("import java.util.List; class Demo {List<String> values; Hidden x;}","package draft; class Hidden{}")){assertTrue(c.autoImports(file).isEmpty());assertEquals("import java.util.List; class Demo {List<String> values; Hidden x;}",c.applyAutoImports(file,Collections.emptyMap()));}
 }
 @Test public void choicesAreRecomputedAfterPeerDraftChanges()throws Exception{
  Map<String,String> old;
  try(JavaAnalysis c=engine("class Demo {Q x;}","package draft; public class Q{}")){old=choose(c);assertEquals("draft.Q",old.get("Q"));}
  try(JavaAnalysis c=engine("class Demo {Q x;}","package draft; class DiskQ{}")){assertThrows(IOException.class,()->c.applyAutoImports(file,old));}
 }
 @Test public void rejectsSelectedTypeThatIntroducesGenericArityError()throws Exception{
  try(JavaAnalysis c=engine("class Demo {List<String> values;}")){Map<String,String> selected=choose(c);selected.put("List","java.awt.List");assertThrows(IOException.class,()->c.applyAutoImports(file,selected));}
 }
}
