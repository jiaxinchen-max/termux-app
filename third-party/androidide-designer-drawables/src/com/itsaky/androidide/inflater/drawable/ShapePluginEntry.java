package com.itsaky.androidide.inflater.drawable;

import android.content.Context;
import android.graphics.drawable.Drawable;
import org.xmlpull.v1.XmlPullParser;

/** Java package access to the upstream protected constructor, without widening its visibility. */
public final class ShapePluginEntry {
    public static Drawable parse(Context context,XmlPullParser parser)throws Exception {
        return new ShapeDrawableParser(parser,parser.getDepth()).parse(context);
    }
    private ShapePluginEntry(){ }
}
