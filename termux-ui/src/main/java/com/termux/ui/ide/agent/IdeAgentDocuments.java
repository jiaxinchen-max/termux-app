package com.termux.ui.ide.agent;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

/** Bounded, offline OOXML extraction. No document code or external relationships execute. */
public final class IdeAgentDocuments {
    public static final int TEXT_LIMIT=16000,ZIP_LIMIT=32*1024*1024;
    public static final class Result {
        public final String text,note;public final List<byte[]> images;
        Result(String text,String note,List<byte[]> images){this.text=text;this.note=note;this.images=images;}
    }
    private IdeAgentDocuments(){}
    public static String text(byte[] bytes)throws IOException{
        Charset charset=StandardCharsets.UTF_8;int offset=0;
        if(bytes.length>=2&&bytes[0]==(byte)0xff&&bytes[1]==(byte)0xfe){charset=StandardCharsets.UTF_16LE;offset=2;}
        else if(bytes.length>=2&&bytes[0]==(byte)0xfe&&bytes[1]==(byte)0xff){charset=StandardCharsets.UTF_16BE;offset=2;}
        else if(bytes.length>=3&&bytes[0]==(byte)0xef&&bytes[1]==(byte)0xbb&&bytes[2]==(byte)0xbf)offset=3;
        String value;try{value=charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes,offset,bytes.length-offset)).toString();}
        catch(CharacterCodingException e){throw new IOException("文件不是有效的 UTF-8/UTF-16 文本",e);}
        if(value.length()>TEXT_LIMIT)throw new IOException("文本超过 16000 字符，请缩小文件或内容范围");
        for(int i=0;i<value.length();i++)if(Character.isISOControl(value.charAt(i))&&"\r\n\t\f".indexOf(value.charAt(i))<0)throw new IOException("文件含二进制内容，不能作为文本发送");
        if(value.trim().isEmpty())throw new IOException("文件没有可发送的正文");return value;
    }
    public static Result office(File file,String extension)throws Exception{
        Map<String,byte[]> parts=new HashMap<>();int entries=0,total=0;
        try(ZipInputStream zip=new ZipInputStream(new FileInputStream(file))){
            for(ZipEntry entry;(entry=zip.getNextEntry())!=null;){
                String name=entry.getName();if(++entries>2048||name.startsWith("/")||name.contains("..")||name.contains("\\"))throw new IOException("Office 压缩容器无效或条目过多");
                ByteArrayOutputStream out=new ByteArrayOutputStream();boolean keep=name.endsWith(".xml")||name.endsWith(".rels")||name.matches("(word|xl|ppt)/media/.*");
                byte[] buffer=new byte[8192];for(int n;(n=zip.read(buffer))!=-1;){total+=n;if(total>ZIP_LIMIT)throw new IOException("Office 解压内容超过 32 MiB");if(keep){if(out.size()+n>10*1024*1024)throw new IOException("Office 单项内容过大");out.write(buffer,0,n);}}
                if(keep&&parts.put(name,out.toByteArray())!=null)throw new IOException("Office 包含重复条目");
            }
        }
        StringBuilder body=new StringBuilder();List<byte[]> images=new ArrayList<>();boolean incomplete=false;
        if(extension.equals("docx")){
            X doc=xml(required(parts,"word/document.xml"));document(doc,body);
            for(String name:new TreeSet<>(parts.keySet()))if(name.matches("word/(header[0-9]+|footer[0-9]+|footnotes|endnotes)\\.xml")){append(body,"\n["+name+"]\n");document(xml(parts.get(name)),body);}
        }else if(extension.equals("xlsx")){
            List<String> shared=new ArrayList<>();if(parts.containsKey("xl/sharedStrings.xml"))for(X si:xml(parts.get("xl/sharedStrings.xml")).all("si"))shared.add(si.text("t"));
            X workbook=xml(required(parts,"xl/workbook.xml"));Map<String,String> rels=relationships(required(parts,"xl/_rels/workbook.xml.rels"),"xl/");
            for(X sheet:workbook.all("sheet")){
                String target=rels.get(sheet.attr.getOrDefault("r:id",sheet.attr.get("id")));if(target==null)throw new IOException("工作表关系缺失");append(body,"\n[工作表 "+sheet.attr.get("name")+"]\n");
                for(X row:xml(required(parts,target)).all("row")){for(X cell:row.children){if(!cell.name.equals("c"))continue;String type=cell.attr.get("t"),value=cell.text("v"),formula=cell.text("f");
                    if("s".equals(type)){try{value=shared.get(Integer.parseInt(value));}catch(Exception error){throw new IOException("工作表共享字符串无效",error);}}
                    if("inlineStr".equals(type))value=cell.text("t");
                    append(body,cell.attr.getOrDefault("r","?")+"="+(formula.isEmpty()?value:"公式("+formula+")；缓存值="+value)+"\t");}append(body,"\n");}
            }
        }else if(extension.equals("pptx")){
            X presentation=xml(required(parts,"ppt/presentation.xml"));Map<String,String> rels=relationships(required(parts,"ppt/_rels/presentation.xml.rels"),"ppt/");int index=0;
            for(X slide:presentation.all("sldId")){String target=rels.get(slide.attr.getOrDefault("r:id",slide.attr.get("id")));if(target==null)throw new IOException("幻灯片关系缺失");append(body,"\n[幻灯片 "+(++index)+"]\n");document(xml(required(parts,target)),body);}
        }else throw new IOException("请将旧版 Office 转为 DOCX/XLSX/PPTX 或 PDF");
        for(String name:new TreeSet<>(parts.keySet())){
            if(name.matches("(word|xl|ppt)/media/.*")){
                if(name.toLowerCase(Locale.ROOT).matches(".*\\.(png|jpe?g|webp)"))images.add(parts.get(name));else incomplete=true;
            }
            if(name.contains("/charts/")||name.contains("vbaProject")||name.contains("/embeddings/"))incomplete=true;
            if(name.endsWith(".rels")){int split=name.indexOf("/_rels/");relationships(parts.get(name),split<0?"":name.substring(0,split+1));}
        }
        if(images.size()>20)throw new IOException("文档内嵌图片超过 20 张，请缩小文档或转为所需页的 PDF");
        if(body.toString().trim().isEmpty()&&images.isEmpty())throw new IOException("未提取到可读取内容，请将文档转为 PDF");
        return new Result(body.toString(),"已提取文本/表格和 "+images.size()+" 张图片；保留公式及缓存值，不重新计算。复杂排版/图形不保真，可转 PDF。"+(incomplete?" 含未渲染的图表、嵌入对象或不支持的图片，请确认内容范围。":""),images);
    }
    private static byte[] required(Map<String,byte[]> parts,String name)throws IOException{byte[] data=parts.get(name);if(data==null)throw new IOException("Office 内容缺失："+name);return data;}
    private static void append(StringBuilder target,String value)throws IOException{if(target.length()+value.length()>TEXT_LIMIT)throw new IOException("文档正文超过 16000 字符，请缩小内容或选择所需部分另存");target.append(value);}
    private static void document(X node,StringBuilder out)throws IOException{
        if(node.name.equals("t"))append(out,node.value.toString());
        else if(node.name.equals("tab"))append(out,"\t");
        else if(node.name.equals("br"))append(out,"\n");
        for(X child:node.children)document(child,out);
        if(node.name.equals("p")||node.name.equals("tr"))append(out,"\n");else if(node.name.equals("tc"))append(out,"\t");
    }
    private static Map<String,String> relationships(byte[] bytes,String base)throws Exception{
        Map<String,String> out=new HashMap<>();for(X x:xml(bytes).all("Relationship")){
            if("External".equals(x.attr.get("TargetMode")))throw new IOException("文档含外部关系，请移除外链或转 PDF 后发送");
            String target=x.attr.getOrDefault("Target","");if(target.contains(":")||target.startsWith("/")||target.contains("\\"))throw new IOException("Office 关系路径无效");
            String normalized=java.nio.file.Paths.get(base).resolve(target).normalize().toString();if(normalized.startsWith(".."))throw new IOException("Office 关系路径越界");
            out.put(x.attr.get("Id"),normalized);
        }return out;
    }
    private static final class X {
        final String name;final Map<String,String> attr=new HashMap<>();final List<X> children=new ArrayList<>();final StringBuilder value=new StringBuilder();
        X(String name){this.name=name;}
        List<X> all(String name){List<X> values=new ArrayList<>();collect(name,values);return values;}
        void collect(String target,List<X> values){if(name.equals(target))values.add(this);for(X child:children)child.collect(target,values);}
        String text(String target){StringBuilder text=new StringBuilder();for(X x:all(target))text.append(x.value);return text.toString();}
    }
    private static X xml(byte[] bytes)throws Exception{
        if(bytes.length>2*1024*1024)throw new IOException("文档 XML 内容过大");
        // Reject declarations before parsing as well as disabling expansion in the parser.
        String probe=new String(bytes,StandardCharsets.UTF_8).replace("\u0000","");if(probe.contains("<!DOCTYPE")||probe.contains("<!ENTITY"))throw new IOException("文档 XML 不允许外部实体或 DTD");
        SAXParserFactory factory=SAXParserFactory.newInstance();factory.setNamespaceAware(true);factory.setFeature("http://xml.org/sax/features/external-general-entities",false);factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
        ArrayDeque<X> stack=new ArrayDeque<>();X root=new X("root");stack.push(root);
        factory.newSAXParser().parse(new ByteArrayInputStream(bytes),new DefaultHandler(){
            int count;
            @Override public InputSource resolveEntity(String publicId,String systemId)throws SAXException{throw new SAXException("禁止外部实体");}
            @Override public void startElement(String uri,String local,String q,Attributes attributes)throws SAXException{
                if(stack.size()>128||++count>100000)throw new SAXException("XML 结构过深或节点过多");X x=new X(local.isEmpty()?q:local);
                for(int i=0;i<attributes.getLength();i++){String name=attributes.getLocalName(i);if(name.isEmpty())name=attributes.getQName(i);x.attr.put(name,attributes.getValue(i));if(attributes.getURI(i).endsWith("/relationships"))x.attr.put("r:"+name,attributes.getValue(i));}
                stack.peek().children.add(x);stack.push(x);
            }
            @Override public void characters(char[] chars,int start,int length){stack.peek().value.append(chars,start,length);}
            @Override public void endElement(String uri,String local,String q){stack.pop();}
        });return root;
    }
}
