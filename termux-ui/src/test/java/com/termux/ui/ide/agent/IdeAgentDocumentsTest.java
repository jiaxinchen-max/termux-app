package com.termux.ui.ide.agent;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import static org.junit.Assert.*;

public class IdeAgentDocumentsTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private File zip(String... parts)throws Exception{File file=temporary.newFile();try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(file))){for(int i=0;i<parts.length;i+=2){out.putNextEntry(new ZipEntry(parts[i]));out.write(parts[i+1].getBytes(StandardCharsets.UTF_8));out.closeEntry();}}return file;}
    @Test public void strictTextDecodingRejectsBinaryAndOversize()throws Exception{
        assertEquals("附件内容",IdeAgentDocuments.text("附件内容".getBytes(StandardCharsets.UTF_8)));
        byte[] utf="\ufeff文档".getBytes(StandardCharsets.UTF_16LE);assertEquals("文档",IdeAgentDocuments.text(utf));
        for(byte[] bytes:new byte[][]{{0,1,2},{(byte)0xc3,0x28},new byte[16001]})try{IdeAgentDocuments.text(bytes);fail();}catch(IOException expected){}
    }
    @Test public void docxPreservesParagraphAndTableBoundaries()throws Exception{
        File file=zip("word/document.xml","<w:document xmlns:w='w'><w:body><w:p><w:r><w:t>HELLO_DOC</w:t></w:r></w:p><w:tbl><w:tr><w:tc><w:p><w:r><w:t>CELL_A</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>CELL_B</w:t></w:r></w:p></w:tc></w:tr></w:tbl></w:body></w:document>");
        String text=IdeAgentDocuments.office(file,"docx").text;assertTrue(text.startsWith("HELLO_DOC\n"));assertTrue(text.contains("CELL_A\n\tCELL_B"));
    }
    @Test public void xlsxResolvesSharedInlineAndFormulaValues()throws Exception{
        File file=zip("xl/workbook.xml","<workbook xmlns:r='http://schemas.openxmlformats.org/officeDocument/2006/relationships'><sheets><sheet name='Budget' r:id='r1'/></sheets></workbook>","xl/_rels/workbook.xml.rels","<Relationships><Relationship Id='r1' Target='worksheets/sheet1.xml'/></Relationships>","xl/sharedStrings.xml","<sst><si><t>SHARED_VALUE</t></si></sst>","xl/worksheets/sheet1.xml","<worksheet><sheetData><row><c r='A1' t='s'><v>0</v></c><c r='B1' t='inlineStr'><is><t>INLINE_VALUE</t></is></c><c r='C1'><f>SUM(A2:A3)</f><v>42</v></c></row></sheetData></worksheet>");
        String text=IdeAgentDocuments.office(file,"xlsx").text;assertTrue(text.contains("工作表 Budget"));assertTrue(text.contains("A1=SHARED_VALUE"));assertTrue(text.contains("B1=INLINE_VALUE"));assertTrue(text.contains("SUM(A2:A3)"));assertTrue(text.contains("缓存值=42"));
    }
    @Test public void pptxUsesPresentationOrderAndAllowsSafeParentRelationships()throws Exception{
        File file=zip("ppt/presentation.xml","<presentation xmlns:r='http://schemas.openxmlformats.org/officeDocument/2006/relationships'><sldIdLst><sldId id='256' r:id='second'/><sldId id='257' r:id='first'/></sldIdLst></presentation>","ppt/_rels/presentation.xml.rels","<Relationships><Relationship Id='first' Target='slides/slide1.xml'/><Relationship Id='second' Target='slides/slide2.xml'/></Relationships>","ppt/slides/slide1.xml","<sld><p><t>FIRST_FILE</t></p></sld>","ppt/slides/slide2.xml","<sld><p><t>SECOND_FILE</t></p></sld>","ppt/slides/_rels/slide1.xml.rels","<Relationships><Relationship Id='layout' Target='../slideLayouts/slideLayout1.xml'/></Relationships>");
        String text=IdeAgentDocuments.office(file,"pptx").text;assertTrue(text.indexOf("SECOND_FILE")<text.indexOf("FIRST_FILE"));assertTrue(text.contains("幻灯片 2"));
    }
    @Test public void rejectsXmlEntitiesAndExternalRelationships()throws Exception{
        for(File file:new File[]{zip("word/document.xml","<!DOCTYPE x [<!ENTITY leak SYSTEM 'file:///etc/passwd'>]><document><t>&leak;</t></document>"),zip("word/document.xml","<document><p><t>safe</t></p></document>","word/_rels/document.xml.rels","<Relationships><Relationship Id='x' TargetMode='External' Target='https://example.com/private'/></Relationships>")}){
            try{IdeAgentDocuments.office(file,"docx");fail("unsafe document accepted");}catch(IOException expected){}
        }
    }
    @Test public void rejectsZipTraversalAndTooMuchExtractedText()throws Exception{
        for(File file:new File[]{zip("../word/document.xml","x"),zip("word/document.xml","<document><p><t>"+String.join("",Collections.nCopies(16001,"x"))+"</t></p></document>")})try{IdeAgentDocuments.office(file,"docx");fail();}catch(IOException expected){}
    }
    @Test public void rejectsTooManyZipEntriesByActualCount()throws Exception{
        File file=temporary.newFile();try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(file))){for(int i=0;i<2049;i++){out.putNextEntry(new ZipEntry("entry"+i));out.closeEntry();}}
        try{IdeAgentDocuments.office(file,"docx");fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("条目"));}
    }
}
