package com.termux.ui.ide;

import android.content.Context;
import android.content.res.Configuration;
import com.termux.ide.plugin.api.ResourcePlugin;
import java.io.*;
import java.util.*;

/** File admission and the existing fixed preview profile; matching/ranking belongs to original AAPT. */
final class IdeLayoutConfigurations {
    enum Appearance { LIGHT, DARK, IDE }
    enum Direction { LOCALE, LTR, RTL }

    static Configuration profile(Context context){
        return profile(context,Appearance.LIGHT,Direction.LOCALE);
    }
    static Configuration profile(Context context,Appearance appearance,Direction direction){
        Configuration result=new Configuration(context.getResources().getConfiguration());
        result.screenWidthDp=360;result.screenHeightDp=640;result.smallestScreenWidthDp=360;
        result.orientation=Configuration.ORIENTATION_PORTRAIT;
        int night=appearance==Appearance.IDE?result.uiMode&Configuration.UI_MODE_NIGHT_MASK
            :appearance==Appearance.DARK?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO;
        result.uiMode=Configuration.UI_MODE_TYPE_NORMAL|night;
        int layoutDirection=direction==Direction.LOCALE?result.screenLayout&Configuration.SCREENLAYOUT_LAYOUTDIR_MASK
            :direction==Direction.RTL?Configuration.SCREENLAYOUT_LAYOUTDIR_RTL:Configuration.SCREENLAYOUT_LAYOUTDIR_LTR;
        result.screenLayout=layoutDirection|Configuration.SCREENLAYOUT_SIZE_NORMAL|Configuration.SCREENLAYOUT_LONG_YES|Configuration.SCREENLAYOUT_ROUND_NO;
        return result;
    }
    static boolean qualified(File res){
        File[] files=res.listFiles();if(files==null)return false;
        for(File file:files)if(file.isDirectory()&&file.getName().matches("(?:values|layout|drawable)-[A-Za-z0-9_+.-]+"))return true;
        return false;
    }
    /** Strongest matching folders first; no code or files supplied by a project are loaded. */
    static List<File> directories(File res,String type,ResourcePlugin plugin,Configuration requested,List<String> warnings)throws IOException{
        if(plugin==null)return new ArrayList<>(Collections.singletonList(new File(res,type)));
        File[] all=res.listFiles();if(all==null)return Collections.emptyList();Arrays.sort(all,Comparator.comparing(File::getName));
        List<File> candidates=new ArrayList<>();List<String> qualifiers=new ArrayList<>();
        for(File file:all){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Resource selection cancelled");
            if(!file.getName().matches(type+"(?:-[A-Za-z0-9_+.-]+)?")||!file.isDirectory())continue;
            if(!file.getCanonicalFile().equals(file.getAbsoluteFile())){warnings.add(file.getName()+" (resource directory symlink)");continue;}
            if(candidates.size()>=128){warnings.add(type+" configuration limit");break;}
            candidates.add(file);qualifiers.add(file.getName().equals(type)?"":file.getName().substring(type.length()+1));
        }
        List<String> names=new ArrayList<>();for(File file:candidates)names.add(file.getName());
        List<File> result=new ArrayList<>();for(int index:order(plugin,requested,qualifiers,names,warnings))result.add(candidates.get(index));return result;
    }
    static List<String> folders(Map<String,String> files,String type,ResourcePlugin plugin,Configuration requested,List<String> warnings)throws IOException{
        SortedSet<String> all=new TreeSet<>();for(String path:files.keySet()){String name=path.substring(0,path.indexOf('/'));if(name.matches(type+"(?:-[A-Za-z0-9_+.-]+)?"))all.add(name);}
        if(all.size()>128)throw new IOException("Resource configuration limit");List<String> names=new ArrayList<>(all),qualifiers=new ArrayList<>();for(String name:names)qualifiers.add(name.equals(type)?"":name.substring(type.length()+1));
        List<String> result=new ArrayList<>();for(int index:order(plugin,requested,qualifiers,names,warnings))result.add(names.get(index));return result;
    }
    private static List<Integer> order(ResourcePlugin plugin,Configuration requested,List<String> qualifiers,List<String> names,List<String> warnings)throws IOException{
        ResourcePlugin.Selection selection=plugin.order(requested,qualifiers.toArray(new String[0]));
        Set<Integer> seen=new HashSet<>();List<Integer> result=new ArrayList<>();
        for(int index:selection.order){if(index<0||index>=names.size()||!seen.add(index))throw new IOException("Invalid resource selection index");result.add(index);}
        for(int index:selection.invalid){if(index<0||index>=names.size()||seen.contains(index))throw new IOException("Invalid rejected resource index");warnings.add(names.get(index)+" (invalid or unsupported qualifiers)");}
        return result;
    }
    private IdeLayoutConfigurations(){}
}
