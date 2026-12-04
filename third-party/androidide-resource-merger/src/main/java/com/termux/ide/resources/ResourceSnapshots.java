// SPDX-License-Identifier: GPL-3.0-or-later
package com.termux.ide.resources;
import com.android.ide.common.resources.*;
import com.android.ide.common.rendering.api.ResourceNamespace;
import com.android.utils.StdLogger;
import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import javax.xml.parsers.*;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;

/** Bounded immutable text snapshots; original AGP owns source-set grouping and overlay semantics. */
public final class ResourceSnapshots {
 static final int FILE_BYTES=65536,IMAGE_BYTES=1048576,TOTAL_BYTES=4194304,FILE_COUNT=128;
 static JsonObject merge(JsonObject input)throws Exception{
  JsonArray groups=input.getAsJsonArray("groups");if(groups==null||groups.size()<1||groups.size()>16)throw new IOException("Expected 1..16 source sets");
  DocumentBuilderFactory factory=DocumentBuilderFactory.newInstance();factory.setNamespaceAware(true);factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);factory.setFeature("http://xml.org/sax/features/external-general-entities",false);factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false);factory.setExpandEntityReferences(false);
  Path staging=Files.createTempDirectory("ide-resource-snapshot-");
  try{
   ResourceMerger merger=new ResourceMerger(1,factory);Map<Path,JsonElement> contents=new HashMap<>();int roots=0,files=0,bytes=0,index=0,xmlBytes=0;
   for(JsonElement groupElement:groups){
    JsonObject group=groupElement.getAsJsonObject();String name=group.get("name").getAsString();if(!name.matches("[A-Za-z0-9_.-]{1,64}"))throw new IOException("Invalid source-set name");JsonArray sources=group.getAsJsonArray("roots");if(sources==null||sources.size()<1||sources.size()>16)throw new IOException("Invalid source-set roots");
    ResourceSet set=new ResourceSet(name,ResourceNamespace.RES_AUTO,null,true,null);
    JsonElement dependency=group.get("dependency");
    if(dependency!=null&&(!dependency.isJsonPrimitive()||!dependency.getAsJsonPrimitive().isBoolean()))throw new IOException("Expected boolean dependency marker");
    set.setFromDependency(dependency!=null&&dependency.getAsBoolean());
    for(JsonElement source:sources){
     if(++roots>64)throw new IOException("Resource root limit");Path res=staging.resolve("root"+(index++));Files.createDirectories(res);set.addSource(res.toFile());
     for(var file:source.getAsJsonObject().entrySet()){

      String path=file.getKey();
      boolean xml=path.matches("(?:values(?:-[A-Za-z0-9_+.-]+)?/[A-Za-z0-9_.-]+|(?:layout|drawable|color|mipmap|font)(?:-[A-Za-z0-9_+.-]+)?/[a-z_][a-z0-9_]*)\\.xml");
      boolean image=path.matches("(?:drawable|mipmap)(?:-[A-Za-z0-9_+.-]+)?/[a-z_][a-z0-9_]*(?:\\.9\\.png|\\.(?:png|jpg|jpeg|webp))");
      boolean font=path.matches("font(?:-[A-Za-z0-9_+.-]+)?/[a-z_][a-z0-9_]*\\.(?:ttf|otf)");
      if((!xml&&!image&&!font)||path.length()>256)throw new IOException("Invalid resource snapshot path");
      JsonElement original=file.getValue();byte[] encoded;
      if(xml){
       if(!original.isJsonPrimitive()||!original.getAsJsonPrimitive().isString())throw new IOException("Expected text XML resource");
       String text=original.getAsString();encoded=text.getBytes(StandardCharsets.UTF_8);xmlBytes+=encoded.length;
       if(encoded.length>FILE_BYTES||xmlBytes>1048576)throw new IOException("Resource XML snapshot limit");
       if(text.contains("<!DOCTYPE")||text.contains("<!ENTITY"))throw new IOException("DTD/entity declaration rejected");
       DocumentBuilder parser=factory.newDocumentBuilder();parser.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());validate(parser.parse(new org.xml.sax.InputSource(new StringReader(text))).getDocumentElement());
      }else{
       if(!original.isJsonObject()||original.getAsJsonObject().size()!=1)throw new IOException("Expected binary image resource");
       JsonElement data=original.getAsJsonObject().get("base64");
       if(data==null||!data.isJsonPrimitive()||!data.getAsJsonPrimitive().isString())throw new IOException("Expected base64 image data");
       String base64=data.getAsString();if(base64.length()>1398104)throw new IOException("Binary resource limit");
       try{encoded=Base64.getDecoder().decode(base64);}catch(IllegalArgumentException invalid){throw new IOException("Invalid base64 image",invalid);}
       if(encoded.length==0||encoded.length>IMAGE_BYTES||!Base64.getEncoder().encodeToString(encoded).equals(base64))throw new IOException("Noncanonical or oversized binary resource");
      }
      bytes+=encoded.length;if(++files>FILE_COUNT||bytes>TOTAL_BYTES)throw new IOException("Resource snapshot limit");
      Path target=res.resolve(path).normalize();if(!target.startsWith(res))throw new IOException("Resource path escapes snapshot");Files.createDirectories(target.getParent());Files.write(target,encoded);contents.put(target.toAbsolutePath(),original.deepCopy());
     }
    }
    set.loadFromFiles(new StdLogger(StdLogger.Level.ERROR),factory);merger.addDataSet(set);
   }
   JsonObject output=new JsonObject();Map<String,Document> values=new TreeMap<>();merger.mergeData(new MergeConsumer<ResourceMergerItem>(){
    public void start(DocumentBuilderFactory ignored){}public void end(){}public void removeItem(ResourceMergerItem old,ResourceMergerItem replacement){}public boolean ignoreItemInMerge(ResourceMergerItem item){return false;}
    public void addItem(ResourceMergerItem item)throws ConsumerException{try{
     String qualifier=item.getQualifiers(),suffix=qualifier.isEmpty()?"":"-"+qualifier;Node node=item.getValue();
     if(item.isFileBased()){
      String type=item.getType().getName();if(!type.equals("layout")&&!type.equals("drawable")&&!type.equals("color")&&!type.equals("mipmap")&&!type.equals("font"))throw new IOException("Unsupported file resource: "+type);
      Path file=item.getFile().toPath().toAbsolutePath();JsonElement content=contents.get(file);if(content==null)throw new IOException("Selected resource outside snapshot");output.add(type+suffix+"/"+file.getFileName(),content.deepCopy());
     }else if(node!=null){
      Document document=values.get(suffix);if(document==null){document=factory.newDocumentBuilder().newDocument();Element root=document.createElement("resources");root.setAttributeNS("http://www.w3.org/2000/xmlns/","xmlns:android","http://schemas.android.com/apk/res/android");document.appendChild(root);values.put(suffix,document);}document.getDocumentElement().appendChild(document.importNode(node,true));
     }
    }catch(Exception e){throw new ConsumerException(e);}}
   },false);
   for(var value:values.entrySet()){
    Document chunk=resources(factory);int estimate=256,page=0,elements=0;NodeList nodes=value.getValue().getDocumentElement().getChildNodes();
    for(int i=0;i<nodes.getLength();i++){
     Node node=nodes.item(i);int nodeElements=validate(node);if(nodeElements>255)throw new IOException("Merged resource node limit");int size=serialize(node).getBytes(StandardCharsets.UTF_8).length;if(size>FILE_BYTES-256)throw new IOException("Merged resource entry limit");
     if((estimate+size>60000||elements+nodeElements>255)&&chunk.getDocumentElement().hasChildNodes()){emit(output,value.getKey(),page++,chunk);chunk=resources(factory);estimate=256;elements=0;}
     chunk.getDocumentElement().appendChild(chunk.importNode(node,true));estimate+=size;elements+=nodeElements;
    }
    if(chunk.getDocumentElement().hasChildNodes())emit(output,value.getKey(),page,chunk);
   }
   if(output.size()>256)throw new IOException("Merged file count limit");
   int outputBytes=output.toString().getBytes(StandardCharsets.UTF_8).length;if(outputBytes>6*1024*1024)throw new IOException("Merged snapshot limit");JsonObject result=new JsonObject();result.add("files",output);result.addProperty("sourceSets",groups.size());result.addProperty("roots",roots);result.addProperty("inputFiles",files);result.addProperty("engine","agp-sdk-common-31.6.1");return result;
  }finally{try(var paths=Files.walk(staging)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}}
 }
 static Document resources(DocumentBuilderFactory factory)throws Exception{Document doc=factory.newDocumentBuilder().newDocument();Element root=doc.createElement("resources");root.setAttributeNS("http://www.w3.org/2000/xmlns/","xmlns:android","http://schemas.android.com/apk/res/android");doc.appendChild(root);return doc;}
 static String serialize(Node node)throws Exception{StringWriter writer=new StringWriter();Transformer transformer=TransformerFactory.newInstance().newTransformer();transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION,"yes");transformer.transform(new DOMSource(node),new StreamResult(writer));return writer.toString();}
 static void emit(JsonObject output,String suffix,int page,Document document)throws Exception{String xml=serialize(document);if(xml.getBytes(StandardCharsets.UTF_8).length>FILE_BYTES)throw new IOException("Merged values file limit");output.addProperty("values"+suffix+"/merged"+(page==0?"":"_"+page)+".xml",xml);}
 static int validate(Node root)throws IOException{ArrayDeque<Node> nodes=new ArrayDeque<>();ArrayDeque<Integer> depths=new ArrayDeque<>();nodes.push(root);depths.push(0);int count=0;while(!nodes.isEmpty()){Node node=nodes.pop();int depth=depths.pop();if(++count>256||depth>24||node.getNodeName().length()>200)throw new IOException("Resource XML node/depth limit");NamedNodeMap attributes=node.getAttributes();if(attributes!=null){if(attributes.getLength()>64)throw new IOException("Resource XML attribute limit");for(int i=0;i<attributes.getLength();i++)if(attributes.item(i).getNodeName().length()>160||attributes.item(i).getNodeValue().length()>4096)throw new IOException("Resource XML attribute size limit");}for(Node child=node.getFirstChild();child!=null;child=child.getNextSibling())if(child instanceof Element){nodes.push(child);depths.push(depth+1);}}return count;}
}
