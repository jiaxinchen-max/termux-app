import os,sys,pathlib,hashlib
if sys.platform!='linux' or os.environ.get('TERMUX_IDE_REMOTE_BUILD')!='1':raise SystemExit('Signature component adaptation runs on6022 only')
source=pathlib.Path(sys.argv[1]);target=pathlib.Path(sys.argv[2]);raw=source.read_bytes()
assert hashlib.sha256(raw).hexdigest()=='953050e0b71b848c4763448cb27bdbd6722a32c8f839d78a11c7dd8f6e086a6b'
s=raw.decode();s=s.replace('package com.itsaky.androidide.lsp.java.utils;','package com.termux.ide.java.docs;').replace('public class MarkdownHelper {','public class OriginalMarkdownHelper {')
s='\n'.join(l for l in s.split('\n') if not l.startswith('import com.itsaky.androidide.lsp.models.Markup'))
a=s.index('  public static MarkupContent asMarkupContent(');b=s.index('  public static String asMarkdown(DocCommentTree comment)',a);s=s[:a]+s[b:]
anchor='      factory.setNamespaceAware(false);';assert anchor in s;s=s.replace(anchor,anchor+'''
      factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
      factory.setFeature("http://xml.org/sax/features/external-general-entities",false);
      factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
      factory.setXIncludeAware(false);factory.setExpandEntityReferences(false);
      factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD, "");
      factory.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");''')
s=s.replace('      DocumentBuilder builder = factory.newDocumentBuilder();','      DocumentBuilder builder = factory.newDocumentBuilder();\n      builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler());')
s=s.replace('      TransformerFactory tf = TransformerFactory.newInstance();','      TransformerFactory tf = TransformerFactory.newInstance();\n      tf.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD, "");\n      tf.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");')
s=s.replace('    while (!empty(in)) {\n      parseInner(in, out);','    while (!empty(in)) {\n      if (peek(in) == \'}\') throw new IllegalArgumentException("Unbalanced documentation brace");\n      parseInner(in, out);')
target.parent.mkdir(parents=True,exist_ok=True);target.write_text(s)