package com.termux.ui.ide;

import android.content.Context;
import java.io.IOException;
import java.util.*;
import org.json.*;

/** Small persisted option snapshot; XML layout remains in the optional original formatter. */
public final class IdeXmlFormattingSettings {
    private static final String KEY="xmlFormattingOptions";
    public static final List<String> BOOLEANS=Collections.unmodifiableList(Arrays.asList(
        "trimFinalNewLine","insertFinalNewLine","splitAttributes","joinCDataLines","joinCommentLines","joinContentLines",
        "spaceBeforeEmptyCloseTag","preserveEmptyContent","preserveAttributeLineBreaks","closingBracketNewLine","trimTrailingWhitespace"));
    public static final List<String> MODES=Collections.unmodifiableList(Arrays.asList("Collapse","Expand","Ignore"));
    private final JSONObject values;
    private IdeXmlFormattingSettings(JSONObject values){this.values=values;}
    public static IdeXmlFormattingSettings defaults() {
        JSONObject values=new JSONObject();boolean[] flags={false,true,true,false,false,false,true,true,false,false,true};
        try {for(int i=0;i<flags.length;i++)values.put(BOOLEANS.get(i),flags[i]);values.put("maxLineWidth",80).put("preservedNewLines",2).put("emptyElementsBehavior","Collapse");}
        catch(JSONException impossible){throw new IllegalStateException(impossible);}
        return new IdeXmlFormattingSettings(values);
    }
    public static IdeXmlFormattingSettings parse(JSONObject supplied)throws JSONException,IOException {
        if(supplied.length()>15)throw new IOException("Too many XML formatting options");
        JSONObject values=defaults().json();
        for(Iterator<String> keys=supplied.keys();keys.hasNext();) {
            String key=keys.next();Object value=supplied.get(key);
            if(BOOLEANS.contains(key)){if(!(value instanceof Boolean))throw new IOException("Invalid XML boolean");}
            else if(key.equals("emptyElementsBehavior")){if(!(value instanceof String)||!MODES.contains(value))throw new IOException("Invalid XML empty element mode");}
            else if(key.equals("maxLineWidth")||key.equals("preservedNewLines")||key.equals("splitAttributesIndentSize")) {
                if(!(value instanceof Number))throw new IOException("Invalid XML integer");
                Number number=(Number)value;int integer=number.intValue(),min=key.equals("maxLineWidth")?20:0,max=key.equals("maxLineWidth")?500:key.equals("preservedNewLines")?10:16;
                if(number.doubleValue()!=integer||integer<min||integer>max)throw new IOException("XML formatting value out of range");value=integer;
            }else throw new IOException("Unknown XML formatting option");
            values.put(key,value);
        }
        return new IdeXmlFormattingSettings(values);
    }
    public static IdeXmlFormattingSettings load(Context context) {
        try{return parse(new JSONObject(context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).getString(KEY,"{}")));}
        catch(Exception invalid){return defaults();}
    }
    public JSONObject json()throws JSONException{return new JSONObject(values.toString());}
    public String identity(){return values.toString();}
    public void save(Context context)throws IOException {
        if(!context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).edit().putString(KEY,identity()).commit())throw new IOException("Cannot save XML formatting preferences");
    }
}
