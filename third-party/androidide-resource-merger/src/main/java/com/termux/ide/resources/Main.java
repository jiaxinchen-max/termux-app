// SPDX-License-Identifier: GPL-3.0-or-later
package com.termux.ide.resources;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Bounded native Resource protocol, using only verified host-provided components. */
public final class Main {
    private static final int MAX_MESSAGE = 8 * 1024 * 1024;
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();
    public static void main(String[] args) throws Exception {
        InputStream input = new BufferedInputStream(System.in);
        OutputStream output = new BufferedOutputStream(System.out);
        System.setOut(System.err);
        serve(input, output);
    }
    static void serve(InputStream input, OutputStream output) throws Exception {
        byte[] frame;
        while ((frame = readFrame(input)) != null) {
            JsonObject request = JsonParser.parseString(new String(frame, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!request.has("id")) continue;
            JsonObject response = new JsonObject(); response.addProperty("jsonrpc", "2.0"); response.add("id", request.get("id"));
            String method = request.get("method").getAsString();
            try {
                if(method.equals("resources/metadata")){JsonObject metadata=new JsonObject();metadata.addProperty("protocol",1);metadata.addProperty("resources","agp31.6.1-sourcesets-v1");metadata.addProperty("colorXml","source-set-v1");metadata.addProperty("binaryImages","source-set-v1");metadata.addProperty("fontResources","source-set-v1");metadata.addProperty("dependencyResources","agp-ordered-inputs-v1");response.add("result",metadata);}
                else if(method.equals("resources/merge")){JsonObject params=request.getAsJsonObject("params"),result=ResourceSnapshots.merge(params);for(String key:new String[]{"file","version","projectIdentity"})if(params.has(key))result.add(key,params.get(key));response.add("result",result);}
                else if(method.equals("resources/shutdown"))response.add("result",JsonNull.INSTANCE);
                else throw new IOException("Unsupported resource method");
            } catch (Exception error) {
                JsonObject failure = new JsonObject(); failure.addProperty("code", -32000);
                failure.addProperty("message", error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
                response.add("error", failure);
            }
            writeFrame(output, GSON.toJson(response).getBytes(StandardCharsets.UTF_8));
            if (method.equals("resources/shutdown")) return;
        }
    }
    static byte[] readFrame(InputStream input) throws IOException {
        ByteArrayOutputStream header = new ByteArrayOutputStream(); int state = 0, ch;
        while ((ch = input.read()) != -1) {
            header.write(ch);
            if (header.size() > 8192) throw new IOException("Resource protocol header exceeds limit");
            if ((state == 0 || state == 2) && ch == '\r') state++;
            else if ((state == 1 || state == 3) && ch == '\n') state++;
            else state = ch == '\r' ? 1 : 0;
            if (state == 4) break;
        }
        if (ch == -1) { if (header.size() == 0) return null; throw new EOFException("Incomplete Resource protocol header"); }
        int length = -1;
        for (String line : header.toString(StandardCharsets.US_ASCII).split("\r\n")) {
            int colon = line.indexOf(':');
            if (colon >= 0 && line.substring(0, colon).equalsIgnoreCase("Content-Length")) {
                if (length != -1) throw new IOException("Duplicate Resource protocol length");
                try { length = Integer.parseInt(line.substring(colon + 1).trim()); }
                catch (NumberFormatException e) { throw new IOException("Invalid Resource protocol length", e); }
                if (length < 1 || length > MAX_MESSAGE) throw new IOException("Resource protocol message exceeds limit");
            }
        }
        if (length < 1 || length > MAX_MESSAGE) throw new IOException("Resource protocol message exceeds limit");
        byte[] bytes = input.readNBytes(length);
        if (bytes.length != length) throw new EOFException("Incomplete Resource protocol message");
        return bytes;
    }
    static void writeFrame(OutputStream output, byte[] bytes) throws IOException {
        if (bytes.length > MAX_MESSAGE) throw new IOException("Resource response exceeds protocol limit");
        output.write(("Content-Length: " + bytes.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        output.write(bytes); output.flush();
    }
}
