package com.termux.ui.wine.runtime;

import java.math.BigInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Native Wine release versions, distinct from archive revisions and Proton version numbers. */
public final class NativeWineVersions {
    public static final String DEFAULT_ID="glibc_wine_10.0";
    private static final Pattern VERSION=Pattern.compile("glibc_wine_([0-9]+(?:\\.[0-9]+)*)(?:[-_].*)?");
    private NativeWineVersions(){}
    public static String latest(Iterable<String> candidates){
        String latest=DEFAULT_ID;
        for(String candidate:candidates) {
            if(candidate!=null&&VERSION.matcher(candidate).matches()&&compare(candidate,latest)>0)latest=candidate;
        }
        return latest;
    }
    private static int compare(String left,String right){
        Matcher a=VERSION.matcher(left),b=VERSION.matcher(right);a.matches();b.matches();
        return compareReleaseNumbers(a.group(1),b.group(1));
    }
    public static int compareReleaseNumbers(String left,String right){
        String[] x=left.split("\\."),y=right.split("\\.");
        for(int i=0;i<Math.max(x.length,y.length);i++){
            int value=new BigInteger(i<x.length?x[i]:"0").compareTo(new BigInteger(i<y.length?y[i]:"0"));
            if(value!=0)return value;
        }
        return 0;
    }
}
