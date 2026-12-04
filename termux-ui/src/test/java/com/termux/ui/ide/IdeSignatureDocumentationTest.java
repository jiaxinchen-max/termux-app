package com.termux.ui.ide;

import android.content.Context;
import android.text.Spanned;
import android.text.style.StyleSpan;
import com.termux.ui.R;
import java.util.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeSignatureDocumentationTest {
    private final Context context=RuntimeEnvironment.getApplication();
    private JSONObject signature(String label,boolean active,String... types)throws Exception{return new JSONObject().put("label",label).put("parameters",new JSONArray(Arrays.asList(types))).put("active",active).put("activeParameter",types.length==0?-1:types.length-1);}
    @Test public void sourceNamesKeepGenericAndVarargHighlightWhileDocsStaySeparate()throws Exception{
        String type="java.util.Map<java.lang.String,java.lang.Integer>";
        JSONObject value=signature("call("+type+",java.lang.String...)void",true,type,"java.lang.String...")
            .put("parameterNames",new JSONArray().put("values").put("names")).put("documentation","Keeps `names` from the source.");String unchanged=value.toString();
        Spanned rendered=(Spanned)IdeSignatureHelp.display(context,new JSONArray().put(value));String text=rendered.toString();
        assertTrue(text.contains("call("+type+" values,java.lang.String... names)void"));assertTrue(text.endsWith("Keeps `names` from the source."));
        StyleSpan[] spans=rendered.getSpans(0,rendered.length(),StyleSpan.class);assertEquals(1,spans.length);assertEquals("java.lang.String... names",text.substring(rendered.getSpanStart(spans[0]),rendered.getSpanEnd(spans[0])));assertEquals(unchanged,value.toString());
    }
    @Test public void malformedOptionalMetadataFallsBackToExistingTypeLabels()throws Exception{
        for(Object names:Arrays.asList(new JSONArray().put("wrong").put("count"),new JSONArray().put("bad name"),new JSONArray().put(4),"not an array")){
            JSONObject value=signature("call(int)void",false,"int").put("parameterNames",names).put("documentation",new JSONObject());
            assertEquals("call(int)void\n"+context.getString(R.string.ide_java_parameter,1),IdeSignatureHelp.labels(context,new JSONArray().put(value)).get(0));
        }
        JSONObject huge=signature("call(int)void",false,"int").put("documentation",String.join("",Collections.nCopies(4097,"x")));
        assertFalse(IdeSignatureHelp.display(context,new JSONArray().put(huge)).toString().contains("xxxx"));
    }
    @Test public void documentationBudgetKeepsAllLabelsAndPrioritizesResolvedOverload()throws Exception{
        JSONArray values=new JSONArray();String body=String.join("",Collections.nCopies(4000,"d"));
        for(int i=0;i<40;i++)values.put(signature("call"+i+"(int)void",i==39,"int").put("parameterNames",new JSONArray().put("count")).put("documentation",(i==39?"RESOLVED-DOC:":"DOC:"+i+":")+body));
        CharSequence shown=IdeSignatureHelp.display(context,values);assertTrue(shown.length()<=65536);String text=shown.toString();assertTrue(text.contains("RESOLVED-DOC:"));
        for(int i=0;i<40;i++)assertTrue(text.contains("call"+i+"(int count)void"));
    }
}
