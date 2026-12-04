package com.android.aaptcompiler.android;

import android.content.res.Configuration;
import android.os.Build;
import com.android.aaptcompiler.ConfigDescription;
import com.android.aaptcompiler.ConfigDescriptionKt;
import com.termux.ide.plugin.api.ResourcePlugin;
import java.util.*;

/** SDK configuration projection; parsing, matching and ranking stay in pinned original AAPT code. */
public final class OriginalResourceSelector implements ResourcePlugin.RegistryCompiler {
    @Override public TableRegistry openRegistry() { return new com.termux.ide.designer.widgets.OriginalValues.Registry(); }
    @Override public Selection order(Configuration requested,String[] qualifiers) {
        if(requested==null||qualifiers==null||qualifiers.length>128)throw new IllegalArgumentException("Resource configuration limit");
        ConfigDescription target=configuration(requested);
        List<Integer> remaining=new ArrayList<>(),invalid=new ArrayList<>(),result=new ArrayList<>();
        ConfigDescription[] configs=new ConfigDescription[qualifiers.length];
        for(int i=0;i<qualifiers.length;i++) {
            String value=qualifiers[i];
            if(value==null||value.length()>256||!value.matches("[A-Za-z0-9_+.-]*")){invalid.add(i);continue;}
            try { configs[i]=ConfigDescriptionKt.parse(value);if(configs[i].match(target))remaining.add(i); }
            catch(RuntimeException error){invalid.add(i);}
        }
        // ResourceTable stores configurations in natural order before isBetterThan selection.
        remaining.sort((a,b)->configs[a].compareTo(configs[b]));
        // Original isBetterThan defines selection precedence; repeatedly selecting avoids an invented comparator.
        while(!remaining.isEmpty()) {
            int best=remaining.get(0);
            for(int candidate:remaining)if(configs[candidate].isBetterThan(configs[best],target))best=candidate;
            result.add(best);remaining.remove(Integer.valueOf(best));
        }
        return new Selection(array(result),array(invalid));
    }
    @Override public Snapshot compile(Configuration requested,Map<String,String> files)throws java.io.IOException{return com.termux.ide.designer.widgets.OriginalValues.compile(requested,files);}
    @Override public ModuleSnapshot compileModule(Configuration requested,String namespace,Map<String,String> files)throws java.io.IOException{return com.termux.ide.designer.widgets.OriginalValues.compileModule(requested,namespace,files);}
    @Override public ModuleSnapshot compileLinked(Configuration requested,String namespace,Map<String,String> files,java.io.File framework)throws java.io.IOException{return com.termux.ide.designer.widgets.OriginalValues.compileLinked(requested,namespace,files,framework);}
    @Override public ModuleSnapshot compilePackages(Configuration requested,String namespace,Map<String,String> files,List<PackageValues> packages)throws java.io.IOException{return com.termux.ide.designer.widgets.OriginalValues.compilePackages(requested,namespace,files,packages,null);}
    @Override public ModuleSnapshot compileLinkedPackages(Configuration requested,String namespace,Map<String,String> files,List<PackageValues> packages,java.io.File framework)throws java.io.IOException{return com.termux.ide.designer.widgets.OriginalValues.compilePackages(requested,namespace,files,packages,framework);}
    public static ConfigDescription configuration(Configuration requested){
        if(requested==null)throw new IllegalArgumentException("Missing resource configuration");
        Configuration source=new Configuration(requested);
        Locale locale=source.getLocales().isEmpty()?Locale.ROOT:source.getLocales().get(0);
        String language=locale.toLanguageTag();
        ConfigDescription target=ConfigDescriptionKt.parse(language.equals("und")?"":"b+"+language.replace('-','+'));
        if(target.getLocaleScript()[0]==0){LocaleData.localeDataComputeScript(target.getLocaleScript(),target.getLanguage(),target.getCountry());target.setLocaleScriptWasComputed(true);}
        target.setMcc((short)source.mcc);target.setMnc((short)source.mnc);
        target.setScreenWidthDp(source.screenWidthDp);target.setScreenHeightDp(source.screenHeightDp);
        target.setSmallestScreenWidthDp(source.smallestScreenWidthDp);
        target.setOrientation((byte)source.orientation);target.setDensity(source.densityDpi);
        target.setScreenLayout((byte)(source.screenLayout&0xff));target.setScreenLayout2((byte)((source.screenLayout&Configuration.SCREENLAYOUT_ROUND_MASK)>>8));
        target.setUiMode((byte)source.uiMode);target.setColorMode((byte)source.colorMode);
        target.setTouchscreen((byte)source.touchscreen);target.setKeyboard((byte)source.keyboard);target.setNavigation((byte)source.navigation);
        target.setInputFlags((byte)((source.keyboardHidden&3)|((source.navigationHidden&3)<<2)));
        target.setSdkVersion((short)Build.VERSION.SDK_INT);
        return target;
    }
    private static int[] array(List<Integer> source){int[] result=new int[source.size()];for(int i=0;i<result.length;i++)result[i]=source.get(i);return result;}
}
