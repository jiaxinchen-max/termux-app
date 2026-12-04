package com.termux.ui.ide;

import java.util.*;
import org.w3c.dom.*;

/** Typed string flags on render-only clones, never on the editable document or wire XML. */
final class IdeLayoutLiterals {
    private static final String KEY=IdeLayoutLiterals.class.getName();
    @SuppressWarnings("unchecked") private static Set<String> flags(Element element){Object value=element.getUserData(KEY);return value instanceof Set?(Set<String>)value:Collections.emptySet();}
    static boolean isLiteral(Element element,String local){return element.hasAttributeNS(IdeLayoutDocument.ANDROID,local)&&flags(element).contains(local);}
    static void mark(Element element,String local,boolean literal){Set<String> next=new HashSet<>(flags(element));if(literal)next.add(local);else next.remove(local);element.setUserData(KEY,Collections.unmodifiableSet(next),null);}
    static void set(Element element,String qualified,String value,boolean literal){element.setAttributeNS(IdeLayoutDocument.ANDROID,qualified,value);mark(element,qualified.substring(qualified.indexOf(':')+1),literal);}
    static Element copy(Element source,boolean deep){Element copy=(Element)source.cloneNode(deep);copyFlags(source,copy,deep);return copy;}
    private static void copyFlags(Element source,Element target,boolean deep){target.setUserData(KEY,Collections.unmodifiableSet(new HashSet<>(flags(source))),null);if(deep){List<Element> a=IdeLayoutDocument.children(source),b=IdeLayoutDocument.children(target);for(int i=0;i<a.size();i++)copyFlags(a.get(i),b.get(i),true);}}
    private IdeLayoutLiterals(){}
}
