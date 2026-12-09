package com.termux.ui.ide;

import java.io.*;
import java.util.*;
import org.json.*;

/** UI-captured completion receipt, including the exact UTF16 insertion point. */
public final class IdeCompletionSnapshot {
    private static final String XML_NAME = "[\\p{L}_][\\p{L}\\p{N}_.-]*";
    private static final String MANIFEST_LITERAL = "[A-Za-z_][A-Za-z0-9_.]{0,254}";
    private static final String LAYOUT_TAG_NAME = "[\\p{L}_][\\p{L}\\p{N}_.]{0,511}";
    private static final String RESOURCE_VALUE = "@(?:[A-Za-z_][A-Za-z0-9_.]*:)?[a-z_]+/[A-Za-z_][A-Za-z0-9_.]*";
    private static final String DIMENSION_VALUE = "[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:dp|sp|px|in|mm|pt)";
    private static final String FRACTION_VALUE = "[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)%p?";
    private static final String THEME_TOKEN = "\\?[A-Za-z0-9_.:/]*";
    private static final String THEME_VALUE = "\\?(?:(?:[A-Za-z_][A-Za-z0-9_.]*:)?attr/(?:[A-Za-z_][A-Za-z0-9_.]*)?"
        + "|[A-Za-z_][A-Za-z0-9_.]*:|[A-Za-z_][A-Za-z0-9_.]*)";
    private static final Set<String> XML_RESOURCE_DIRECTORIES = new HashSet<>(Arrays.asList(
        "anim", "animator", "color", "drawable", "font", "interpolator", "layout", "menu",
        "mipmap", "navigation", "raw", "transition", "xml"));
    private static final Set<String> JAVA_TYPE_KINDS = new HashSet<>(Arrays.asList(
        "ANNOTATION_TYPE", "CLASS", "ENUM", "INTERFACE", "RECORD"));
    public final IdeDiagnosticsSnapshot sources;
    public final int offset, start, end;
    public final boolean xml, nativeCode;
    public IdeCompletionSnapshot(File project, File file, IdeEditorSession session, int offset) throws IOException {
        this(project, file, session, offset, true);
    }
    public IdeCompletionSnapshot(File project, File file, IdeEditorSession session, int offset, boolean requirePrefix) throws IOException {
        this(new IdeDiagnosticsSnapshot(project, file, session), offset, requirePrefix);
    }
    IdeCompletionSnapshot(IdeDiagnosticsSnapshot sources, int offset, boolean requirePrefix) throws IOException {
        this.sources = sources;
        File file = sources.file;
        xml = isXml(file);
        nativeCode = IdeClangdNavigation.supports(file);
        if (!supports(file) || !boundary(sources.text, offset) || requirePrefix && !canComplete(file, sources.text, offset)) throw new IOException("No supported completion prefix");
        this.offset = offset;
        int from = offset, to = offset;
        while (!xml && from > 0 && Character.isJavaIdentifierPart(sources.text.codePointBefore(from)))
            from -= Character.charCount(sources.text.codePointBefore(from));
        while (!xml && to < sources.text.length() && Character.isJavaIdentifierPart(sources.text.codePointAt(to)))
            to += Character.charCount(sources.text.codePointAt(to));
        start = from; end = to;
    }
    public static boolean isXml(File file) { return file != null && file.getName().endsWith(".xml"); }
    public static boolean supports(File file) {
        if (file == null) return false;
        if (file.getName().endsWith(".java") || IdeClangdNavigation.supports(file)) return true;
        return isXml(file) && (file.getName().equals("AndroidManifest.xml") || XML_RESOURCE_DIRECTORIES.contains(resourceDirectory(file)));
    }
    static boolean isLayoutOrManifestXml(File file) {
        return isXml(file) && (file.getName().equals("AndroidManifest.xml") || resourceDirectory(file).equals("layout"));
    }
    static String layoutTagPrefix(File file, String text, int offset) {
        if (!isXml(file) || !resourceDirectory(file).equals("layout") || !boundary(text, offset)) return null;
        int start = offset;
        while (start > 0) {
            int ch = text.codePointBefore(start);
            if (ch != '.' && ch != '_' && !Character.isLetterOrDigit(ch)) break;
            start -= Character.charCount(ch);
            if (offset - start > 512) return null;
        }
        if (start == 0 || text.charAt(start - 1) != '<') return null;
        String prefix = text.substring(start, offset);
        return prefix.isEmpty() || prefix.matches(LAYOUT_TAG_NAME) ? prefix : null;
    }
    private static String resourceDirectory(File file) {
        String parent = file.getParentFile() == null ? "" : file.getParentFile().getName();
        int qualifier = parent.indexOf('-');
        return qualifier < 0 ? parent : parent.substring(0, qualifier);
    }
    public static boolean canComplete(File file, String text, int offset) {
        if (!supports(file) || !boundary(text, offset) || offset == 0) return false;
        int previous = text.codePointBefore(offset);
        if (IdeClangdNavigation.supports(file) && previous == '>' && offset >= 2 && text.charAt(offset - 2) == '-')
            return true;
        return isXml(file) ? Character.isJavaIdentifierPart(previous) || "</:.-@?%\"'=| \t".indexOf(previous) >= 0
            : canComplete(text, offset);
    }
    private static boolean boundary(String text, long offset) {
        return offset >= 0 && offset <= text.length() && !(offset > 0 && offset < text.length()
            && Character.isHighSurrogate(text.charAt((int)offset - 1)) && Character.isLowSurrogate(text.charAt((int)offset)));
    }
    public static boolean canComplete(String text, int offset) {
        if (offset <= 0 || offset > text.length()) return false;
        if (offset < text.length() && Character.isHighSurrogate(text.charAt(offset - 1))
                && Character.isLowSurrogate(text.charAt(offset))) return false;
        int previous = text.codePointBefore(offset);
        return previous == '.' || Character.isJavaIdentifierPart(previous)
            || previous == ':' && offset >= 2 && text.charAt(offset - 2) == ':';
    }
    public boolean matches(File file, IdeEditorSession session, int left, int right) {
        return left == offset && right == offset && sources.matches(file, session);
    }
    public List<Edit> edits(JSONObject result) throws JSONException, IOException {
        JSONArray items = result.getJSONArray("completions");
        if (items.length() > (xml ? 500 : 1000)) throw new IOException("Too many completion items");
        Object classMatchPreference = result.opt("identifierClassMatchPreference");
        List<Edit> edits = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i); String name = item.getString("name");
            int from = start, to = end;
            if (xml) {
                long left = item.getLong("start"), right = item.getLong("end");
                if (left > offset || right < offset || left > right || !boundary(sources.text, left) || !boundary(sources.text, right))
                    throw new IOException("Invalid XML completion edit range");
                from = (int)left; to = (int)right;
            }
            if (name.isEmpty()) throw new IOException("Empty completion name");
            if (!xml && !Character.isJavaIdentifierStart(name.codePointAt(0)))
                throw new IOException("Invalid Java completion name");
            for (int j = 0; j < name.length();) {
                int point = name.codePointAt(j);
                if (xml ? Character.isISOControl(point) : !Character.isJavaIdentifierPart(point))
                    throw new IOException("Invalid completion name");
                j += Character.charCount(point);
            }
            String typed = sources.text.substring(from, offset);
            boolean xmlAttribute = xml && item.optBoolean("xmlAttribute", false);
            boolean manifestLiteral = item.optBoolean("xmlManifestLiteral", false);
            boolean layoutClass = item.optBoolean("xmlLayoutClass", false);
            boolean structuredValue = item.optBoolean("xmlStructuredValue", false);
            int colon = name.indexOf(':');
            if (xmlAttribute && !name.matches(XML_NAME + ":" + XML_NAME))
                throw new IOException("Invalid qualified XML attribute");
            if (manifestLiteral && (xmlAttribute || !validManifestLiteral(name, from, to)))
                throw new IOException("Invalid Manifest literal completion");
            if (layoutClass && (xmlAttribute || manifestLiteral || !validLayoutClass(name, typed, to)))
                throw new IOException("Invalid layout class completion");
            if (structuredValue && (xmlAttribute || manifestLiteral || layoutClass || !validStructuredValue(name, from, to)))
                throw new IOException("Invalid structured XML value completion");
            if (!manifestLiteral && !layoutClass && !structuredValue && !name.startsWith(typed)
                    && !validIdentifierClassMatch(item, name, typed, classMatchPreference)
                    && !(xmlAttribute && typed.indexOf(':') < 0 && name.substring(colon + 1).startsWith(typed))) continue;
            if ((long)sources.text.length() - (to - from) + name.length() > IdeEditorBuffer.MAX_LENGTH)
                throw new IOException("Completion exceeds editor capacity");
            int importOffset = -1; String importText = "";
            JSONObject imported = item.optJSONObject("importEdit");
            if (imported != null) {
                if (xml) throw new IOException("XML candidate cannot add a Java import");
                String qualified = imported.getString("name");
                Object staticValue = imported.opt("staticImport");
                if (staticValue != null && !(staticValue instanceof Boolean)) throw new IOException("Invalid import kind");
                boolean staticImport = Boolean.TRUE.equals(staticValue);
                if (staticImport && !Arrays.asList("METHOD", "FIELD", "ENUM_CONSTANT").contains(item.optString("kind")))
                    throw new IOException("Invalid static import member kind");
                String[] segments = qualified.split("\\.", -1);
                if (segments.length < 2 || qualified.length() > 1024 || !segments[segments.length - 1].equals(name))
                    throw new IOException("Invalid imported name");
                for (String segment : segments) {
                    if (segment.isEmpty() || !Character.isJavaIdentifierStart(segment.codePointAt(0))) throw new IOException("Invalid import identifier");
                    for (int j = 0; j < segment.length();) {
                        int point = segment.codePointAt(j);
                        if (!Character.isJavaIdentifierPart(point) || Character.isIdentifierIgnorable(point))
                            throw new IOException("Invalid import identifier");
                        j += Character.charCount(point);
                    }
                }
                long position = imported.getLong("offset");
                if (position > from || !boundary(sources.text, position)) throw new IOException("Invalid import edit position");
                importOffset = (int)position; importText = imported.getString("text");
                String newline = sources.text.contains("\r\n") ? "\r\n" : "\n";
                String pattern = "(?:" + java.util.regex.Pattern.quote(newline) + "){0,1}"
                    + java.util.regex.Pattern.quote("import " + (staticImport ? "static " : "") + qualified + ";")
                    + "(?:" + java.util.regex.Pattern.quote(newline) + "){1,2}";
                if (!importText.matches(pattern)) throw new IOException("Invalid Java import edit");
            }
            if (item.has("namespaceEdit")) {
                if (!xmlAttribute || importOffset >= 0) throw new IOException("Unexpected XML namespace edit");
                JSONObject declaration = item.getJSONObject("namespaceEdit");
                String namespacePrefix = declaration.getString("prefix"), uri = declaration.getString("uri");
                String expected = namespacePrefix.matches("android[2-9]?") ? "http://schemas.android.com/apk/res/android"
                    : namespacePrefix.matches("app[2-9]?") ? "http://schemas.android.com/apk/res-auto" : "";
                long position = declaration.getLong("offset");
                if (!namespacePrefix.equals(name.substring(0, colon)) || expected.isEmpty() || !expected.equals(uri)
                    || position <= 0 || position >= from || !boundary(sources.text, position))
                    throw new IOException("Invalid XML namespace declaration");
                int anchor = sources.text.lastIndexOf('<', (int)position - 1);
                if (anchor < 0 || !Character.isWhitespace(sources.text.charAt((int)position))
                    || !sources.text.substring(anchor + 1, (int)position).matches(XML_NAME + "(?::" + XML_NAME + ")?"))
                    throw new IOException("Invalid XML namespace insertion point");
                importOffset = (int)position;
                importText = " xmlns:" + namespacePrefix + "=\"" + expected + "\"";
            }
            String kind="";Object kindValue=item.opt("kind");
            if(kindValue!=null&&kindValue!=JSONObject.NULL){if(!(kindValue instanceof String)||!((String)kindValue).matches("[A-Z][A-Z_]{0,63}"))throw new IOException("Invalid completion kind");kind=(String)kindValue;}
            String detail = item.getString("detail");
            IdeCompletionCall call = null;
            if (!xml && kind.equals("METHOD") && !hasOpeningParenthesis(to)) {
                if (nativeCode) call = IdeCompletionCall.nativeItem(item.optJSONArray("typeArguments"), item.optJSONArray("callArguments"));
                else if (!isJavaMemberReference(from)) call = IdeCompletionCall.javaMethod(detail);
            }
            long length = (long)sources.text.length() - (to - from) + name.length() + importText.length();
            if (length > IdeEditorBuffer.MAX_LENGTH) throw new IOException("Completion and import exceed editor capacity");
            if (call != null && length + call.length() > IdeEditorBuffer.MAX_LENGTH) continue;
            ApiInfo api=null;
            if(item.has("api")&&!item.isNull("api")){
                JSONObject info=item.optJSONObject("api");if(info==null)throw new IOException("Invalid completion API info");
                api=new ApiInfo(apiLevel(info,"since",1),apiLevel(info,"deprecated",0),apiLevel(info,"removed",0));
            }
            edits.add(new Edit(from, to, name, detail, importOffset, importText, kind, api, call));
        }
        return Collections.unmodifiableList(edits);
    }
    private boolean hasOpeningParenthesis(int position) {
        String text = sources.text;
        while (position < text.length()) {
            if (Character.isWhitespace(text.charAt(position))) position++;
            else if (text.startsWith("/*", position)) {
                int close = text.indexOf("*/", position + 2);
                if (close < 0) return false;
                position = close + 2;
            } else if (text.startsWith("//", position)) {
                while (position < text.length() && "\r\n".indexOf(text.charAt(position)) < 0) position++;
            } else return text.charAt(position) == '(';
        }
        return false;
    }

    private boolean isJavaMemberReference(int position) {
        String text = sources.text;
        while (position > 0 && Character.isWhitespace(text.charAt(position - 1))) position--;
        if (position > 0 && text.charAt(position - 1) == '>') {
            int depth = 1;
            position--;
            while (position > 0 && depth > 0) {
                char ch = text.charAt(--position);
                if (ch == '>') depth++;
                if (ch == '<') depth--;
                if (ch == ';' || ch == '{' || ch == '}') return false;
            }
            while (position > 0 && Character.isWhitespace(text.charAt(position - 1))) position--;
        }
        return position >= 2 && text.startsWith("::", position - 2);
    }
    private boolean validIdentifierClassMatch(JSONObject item, String name, String typed, Object preference) {
        if (xml || !(preference instanceof Boolean) || typed.isEmpty() || typed.length() > 128
                || !JAVA_TYPE_KINDS.contains(item.optString("kind"))
                || (!((Boolean)preference) && !Character.isUpperCase(typed.codePointAt(0)))) return false;
        int preceding = start - 1;
        while (preceding >= 0 && Character.isWhitespace(sources.text.charAt(preceding))) preceding--;
        if (preceding >= 0 && ".:".indexOf(sources.text.charAt(preceding)) >= 0) return false;
        String level = item.optString("identifierClassMatch");
        // The pinned JVM component verifies the fuzzy ratio; limit edits to this identifier and a validated import.
        if (level.equals("PARTIAL_MATCH")) return true;
        String lowerName = name.toLowerCase(Locale.ROOT), lowerPrefix = typed.toLowerCase(Locale.ROOT);
        return level.equals("CASE_INSENSITIVE_EQUAL") && lowerName.equals(lowerPrefix)
            || level.equals("CASE_INSENSITIVE_PREFIX") && lowerName.startsWith(lowerPrefix)
                && lowerName.length() > lowerPrefix.length();
    }
    private boolean validManifestLiteral(String name, int from, int to) {
        return "AndroidManifest.xml".equals(sources.file.getName()) && name.matches(MANIFEST_LITERAL) && isQuotedValue(from, to)
            && sources.text.substring(from, to).matches("[A-Za-z0-9_.]{0,255}");
    }
    private boolean validStructuredValue(String name, int from, int to) {
        if (!xml || name.length() > 512 || !isQuotedValue(from, to)) return false;
        String old = sources.text.substring(from, to);
        if (name.startsWith("?")) return name.matches(THEME_VALUE) && old.length() <= 512 && old.matches(THEME_TOKEN)
            && name.startsWith(sources.text.substring(from, offset));
        if (name.matches(FRACTION_VALUE)) return old.length() <= 128 && old.matches("[+\\-.0-9]*%?p?")
            && name.startsWith(sources.text.substring(from, offset));
        return (name.matches(RESOURCE_VALUE) || name.matches(DIMENSION_VALUE)) && old.matches("[+\\-.\\p{L}\\p{N}_]{0,128}");
    }
    private boolean isQuotedValue(int from, int to) {
        if (from == 0) return false;
        char quote = sources.text.charAt(from - 1);
        return (quote == '\'' || quote == '"') && (to == sources.text.length() || sources.text.charAt(to) == quote);
    }
    private boolean validLayoutClass(String name, String typed, int to) {
        String prefix = layoutTagPrefix(sources.file, sources.text, offset);
        return name.matches(LAYOUT_TAG_NAME) && typed.equals(prefix)
            && sources.text.substring(offset, to).matches("[\\p{L}\\p{N}_.]{0,512}")
            && (to == sources.text.length() || " />\t\r\n".indexOf(sources.text.charAt(to)) >= 0);
    }
    private static int apiLevel(JSONObject info,String key,int fallback)throws IOException {
        Object raw=info.opt(key);if(raw==null)return fallback;
        if(!(raw instanceof Integer)&&!(raw instanceof Long))throw new IOException("Invalid completion API level");
        long value=((Number)raw).longValue();if(value<(key.equals("since")?1:0)||value>255)throw new IOException("Invalid completion API level");return(int)value;
    }
    public static final class ApiInfo {
        public final int since,deprecated,removed;
        ApiInfo(int since,int deprecated,int removed){this.since=since;this.deprecated=deprecated;this.removed=removed;}
        public String text(android.content.Context context){
            List<String> parts=new ArrayList<>();if(since>1)parts.add(context.getString(com.termux.ui.R.string.ide_completion_api_since,since));
            if(deprecated>0)parts.add(context.getString(com.termux.ui.R.string.ide_completion_api_deprecated,deprecated));
            if(removed>0)parts.add(context.getString(com.termux.ui.R.string.ide_completion_api_removed,removed));return android.text.TextUtils.join(" · ",parts);
        }
    }
    public static final class Edit {
        public final int start, end;
        public final String name, detail, importText,kind;
        public final ApiInfo api;
        public final int importOffset;
        final IdeCompletionCall call;
        Edit(int start, int end, String name, String detail) { this(start, end, name, detail, -1, ""); }
        Edit(int start, int end, String name, String detail, int importOffset, String importText) {
            this(start,end,name,detail,importOffset,importText,"",null);
        }
        Edit(int start,int end,String name,String detail,int importOffset,String importText,String kind,ApiInfo api){
            this(start, end, name, detail, importOffset, importText, kind, api, null);
        }
        Edit(int start, int end, String name, String detail, int importOffset, String importText,
                String kind, ApiInfo api, IdeCompletionCall call) {
            this.start = start; this.end = end; this.name = name; this.detail = detail;
            this.importOffset = importOffset; this.importText = importText;
            this.kind=kind;this.api=api;
            this.call = call;
        }
        public int caret() { return start + name.length() + importText.length(); }
    }
}
