package com.termux.ide.xml;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Bounded native XML protocol, using only verified host-provided components. */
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
                if (method.equals("xml/metadata")) {
                    JsonObject metadata = new JsonObject(); metadata.addProperty("protocol", 1);
                    metadata.addProperty("formatter", "AndroidIDE@77ee1a3");
                    metadata.addProperty("completion", "aapt-manifest-layout-v1");
                    metadata.addProperty("sdkCache", "sha256-projection-v1"); response.add("result", metadata);
                } else if (method.equals("xml/shutdown")) response.add("result", JsonNull.INSTANCE);
                else if (method.equals("xml/complete")) response.add("result", XmlCompletion.complete(request.getAsJsonObject("params")));
                else if (method.equals("xml/format")) {
                    JsonObject params = request.getAsJsonObject("params");
                    File file = new File(params.get("file").getAsString()).getCanonicalFile();
                    if (!file.getName().endsWith(".xml")) throw new IOException("Expected an XML document");
                    String formatted = XmlFormat.format(params.get("text").getAsString(), file.toURI().toString());
                    JsonObject result = new JsonObject(); result.addProperty("formatted", formatted);
                    result.addProperty("file", file.getPath()); result.add("version", params.get("version"));
                    result.add("projectIdentity", params.get("projectIdentity")); response.add("result", result);
                } else throw new IOException("Unsupported XML language method: " + method);
            } catch (Exception error) {
                JsonObject failure = new JsonObject(); failure.addProperty("code", -32000);
                failure.addProperty("message", error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
                response.add("error", failure);
            }
            writeFrame(output, GSON.toJson(response).getBytes(StandardCharsets.UTF_8));
            if (method.equals("xml/shutdown")) return;
        }
    }
    static byte[] readFrame(InputStream input) throws IOException {
        ByteArrayOutputStream header = new ByteArrayOutputStream(); int state = 0, ch;
        while ((ch = input.read()) != -1) {
            header.write(ch);
            if (header.size() > 8192) throw new IOException("XML protocol header exceeds limit");
            if ((state == 0 || state == 2) && ch == '\r') state++;
            else if ((state == 1 || state == 3) && ch == '\n') state++;
            else state = ch == '\r' ? 1 : 0;
            if (state == 4) break;
        }
        if (ch == -1) { if (header.size() == 0) return null; throw new EOFException("Incomplete XML protocol header"); }
        int length = -1;
        for (String line : header.toString(StandardCharsets.US_ASCII).split("\r\n")) {
            int colon = line.indexOf(':');
            if (colon >= 0 && line.substring(0, colon).equalsIgnoreCase("Content-Length")) {
                if (length != -1) throw new IOException("Duplicate XML protocol length");
                try { length = Integer.parseInt(line.substring(colon + 1).trim()); }
                catch (NumberFormatException e) { throw new IOException("Invalid XML protocol length", e); }
                if (length < 1 || length > MAX_MESSAGE) throw new IOException("XML protocol message exceeds limit");
            }
        }
        if (length < 1 || length > MAX_MESSAGE) throw new IOException("XML protocol message exceeds limit");
        byte[] bytes = input.readNBytes(length);
        if (bytes.length != length) throw new EOFException("Incomplete XML protocol message");
        return bytes;
    }
    static void writeFrame(OutputStream output, byte[] bytes) throws IOException {
        if (bytes.length > MAX_MESSAGE) throw new IOException("XML response exceeds protocol limit");
        output.write(("Content-Length: " + bytes.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        output.write(bytes); output.flush();
    }
}
