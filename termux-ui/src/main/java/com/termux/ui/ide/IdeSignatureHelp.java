package com.termux.ui.ide;

import android.content.Context;
import com.termux.ui.R;
import java.io.IOException;
import java.util.*;
import org.json.*;

/** Bounded native signature rows; optional source metadata never displaces valid type labels. */
public final class IdeSignatureHelp {
    private static final int DISPLAY_LIMIT=65536;
    private IdeSignatureHelp() { }
    private static final class Row {
        String label,base,documentation;
        List<String> parameters;
        int parameter;
        boolean active,includeDocumentation;
        String text(){return includeDocumentation?base+"\n"+documentation:base;}
    }
    public static CharSequence display(Context context,JSONArray signatures)throws IOException,JSONException {
        List<Row> rows=rows(context,signatures);
        android.text.SpannableStringBuilder display=new android.text.SpannableStringBuilder();
        for(Row row:rows){
            if(display.length()>0)display.append("\n\n");int start=display.length();display.append(row.text());
            if(row.parameter<0)continue;
            int from=0;for(int p=0;p<row.parameter;p++)from+=row.parameters.get(p).length()+1;
            int base=start+row.base.indexOf(row.label)+row.label.indexOf('(')+1;
            int to=base+from+row.parameters.get(row.parameter).length();from+=base;
            display.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),from,to,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            display.setSpan(new android.text.style.ForegroundColorSpan(androidx.core.content.ContextCompat.getColor(context,R.color.local_games_primary_text)),from,to,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return display;
    }
    public static List<String> labels(Context context,JSONArray signatures)throws IOException,JSONException {
        List<String> result=new ArrayList<>();for(Row row:rows(context,signatures))result.add(row.text());return result;
    }
    private static List<Row> rows(Context context,JSONArray signatures)throws IOException,JSONException {
        List<Row> result=readRows(context,signatures,true);int baseSize=baseSize(result);
        if(baseSize>DISPLAY_LIMIT){result=readRows(context,signatures,false);baseSize=baseSize(result);}
        if(baseSize>DISPLAY_LIMIT)throw new IOException("Signature display exceeds capacity");
        int budget=DISPLAY_LIMIT-baseSize;
        // Resolved overload documentation gets the remaining space first; all labels remain visible.
        for(int pass=0;pass<2;pass++)for(Row row:result)if(row.active==(pass==0)&&row.documentation!=null){
            int size=row.documentation.length()+1;if(size<=budget){row.includeDocumentation=true;budget-=size;}
        }
        return result;
    }
    private static int baseSize(List<Row> rows){int size=Math.max(0,rows.size()-1)*2;for(Row row:rows)size+=row.base.length();return size;}
    private static List<Row> readRows(Context context,JSONArray signatures,boolean useNames)throws IOException,JSONException {
        if(signatures.length()>256)throw new IOException("Too many signatures");List<Row> result=new ArrayList<>();
        for(int i=0;i<signatures.length();i++){
            JSONObject signature=signatures.getJSONObject(i);String label=signature.getString("label");JSONArray types=signature.getJSONArray("parameters");int active=signature.getInt("activeParameter");
            if(label.isEmpty()||label.length()>8192||types.length()>256||active< -1||active>=types.length())throw new IOException("Invalid signature or active parameter");
            List<String> raw=new ArrayList<>();for(int p=0;p<types.length();p++){
                Object value=types.get(p);if(!(value instanceof String)||((String)value).isEmpty()||((String)value).length()>8192)throw new IOException("Invalid signature parameter");raw.add((String)value);
            }
            String original=String.join(",",raw);int opening=label.indexOf('(');
            if(opening<0||!label.startsWith(original+")",opening+1))throw new IOException("Signature parameter text mismatch");
            List<String> shown=raw;JSONArray names=useNames?signature.optJSONArray("parameterNames"):null;
            if(names!=null&&names.length()==raw.size()){
                List<String> named=new ArrayList<>();boolean valid=true;
                for(int p=0;p<raw.size();p++){Object value=names.get(p);if(!(value instanceof String)||!identifier((String)value)){valid=false;break;}named.add(raw.get(p)+" "+value);}
                if(valid)shown=named;
            }
            Row row=new Row();row.parameters=shown;row.parameter=active;row.active=signature.getBoolean("active");
            row.label=label.substring(0,opening+1)+String.join(",",shown)+label.substring(opening+1+original.length());
            row.base=row.active?context.getString(R.string.ide_java_resolved_signature,row.label):row.label;
            if(active>=0)row.base+="\n"+context.getString(R.string.ide_java_parameter,active+1);
            Object documentation=signature.opt("documentation");
            if(documentation instanceof String&&!((String)documentation).trim().isEmpty()&&((String)documentation).length()<=4096)row.documentation=(String)documentation;
            result.add(row);
        }
        return result;
    }
    private static boolean identifier(String name){
        if(name.isEmpty()||name.length()>256||!Character.isJavaIdentifierStart(name.codePointAt(0)))return false;
        for(int i=0;i<name.length();){int point=name.codePointAt(i);if(!Character.isJavaIdentifierPart(point)||Character.isISOControl(point))return false;i+=Character.charCount(point);}return true;
    }
}
