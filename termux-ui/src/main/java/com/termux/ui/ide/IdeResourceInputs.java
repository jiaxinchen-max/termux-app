package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.*;
import java.nio.*;

/** Opens admitted resource files against an immutable editor receipt; never writes drafts to disk. */
final class IdeResourceInputs {
    static InputStream open(File file,IdeDiagnosticsSnapshot receipt,int limit)throws IOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Resource snapshot cancelled");
        if(receipt!=null&&file.getCanonicalPath().startsWith(receipt.project.getCanonicalPath()+File.separator)){
            String text=receipt.resourceText(file);
            if(text!=null){if(text.length()>limit)throw new IOException("Resource draft size limit");ByteBuffer encoded=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(text));if(encoded.remaining()>limit)throw new IOException("Resource draft byte limit");byte[] bytes=new byte[encoded.remaining()];encoded.get(bytes);return new ByteArrayInputStream(bytes);}
        }
        return new FileInputStream(file);
    }
    private IdeResourceInputs(){}
}
