package com.termux.ui.ide;

import java.util.*;

/** Attribute hints and the visual properties supplied by native constructors. */
final class IdeLayoutWidgets {
    static boolean rawValues(com.termux.ide.plugin.api.WidgetPlugin plugin){try{return plugin!=null&&plugin.rawValues();}catch(AbstractMethodError oldPayload){return false;}}
    static final Set<String> COMPOUND_DRAWABLES=names("drawableLeft drawableTop drawableRight drawableBottom drawableStart drawableEnd");
    static final Set<String> SDK_TEXT_APPEARANCE=names("ellipsize lines maxLines minLines lineHeight singleLine drawablePadding"
        +" lineSpacingExtra lineSpacingMultiplier includeFontPadding breakStrategy hyphenationFrequency drawableTint drawableTintMode");
    static final Set<String> SDK_IMAGE_TINT=names("tint tintMode");
    static final Set<String> SDK_CHECK_MARK_TINT=names("checkMarkTint checkMarkTintMode");
    static final Set<String> COMMON=names("alpha rotation rotationX rotationY scaleX scaleY elevation translationX translationY translationZ transformPivotX transformPivotY minWidth minHeight clipToOutline contextClickable defaultFocusHighlightEnabled duplicateParentState fadeScrollbars fadingEdgeLength filterTouchesWhenObscured drawingCacheQuality textAlignment textDirection scrollX scrollY");
    static final Set<String> GROUP=names("animateLayoutChanges clipChildren clipToPadding descendantFocusability layoutMode");
    static Set<String> names(String words){return new LinkedHashSet<>(Arrays.asList(words.split(" ")));}
    static Set<String> hints(String tag){
        Set<String> result=new LinkedHashSet<>(COMMON);
        if(IdeLayoutDocument.container(tag))result.addAll(GROUP);
        if(Arrays.asList("Chronometer","TextClock","DigitalClock","TextView","Button","EditText","AutoCompleteTextView","MultiAutoCompleteTextView","CheckedTextView","CheckBox","RadioButton","Switch","ToggleButton").contains(tag)){
            result.addAll(SDK_TEXT_APPEARANCE);
            result.addAll(names("autoLink linksClickable marqueeRepeatLimit"));
            result.addAll(COMPOUND_DRAWABLES);
        }
        if(tag.equals("AutoCompleteTextView")||tag.equals("MultiAutoCompleteTextView"))result.addAll(names("completionHint completionThreshold dropDownWidth dropDownHeight"));
        if(tag.equals("CheckedTextView"))result.addAll(SDK_CHECK_MARK_TINT);
        if(tag.equals("ImageView")||tag.equals("ImageButton")||tag.equals("QuickContactBadge")){
            result.addAll(names("baseline baselineAlignBottom cropToPadding maxWidth maxHeight"));
            result.addAll(SDK_IMAGE_TINT);
        }
        if(tag.equals("Switch"))result.addAll(names("showText splitTrack switchMinWidth switchPadding thumbTextPadding textOn textOff"));
        if(tag.equals("RadioGroup"))result.add("checkedButton");
        if(tag.equals("ToggleButton"))result.addAll(names("textOn textOff"));
        if(tag.equals("RatingBar"))result.addAll(names("numStars rating stepSize isIndicator"));
        if(tag.equals("LinearLayout")||tag.equals("RadioGroup"))result.addAll(names("baselineAligned baselineAlignedChildIndex measureWithLargestChild weightSum"));
        if(Arrays.asList("FrameLayout","ScrollView","HorizontalScrollView").contains(tag))result.add("measureAllChildren");
        if(tag.equals("ScrollView")||tag.equals("HorizontalScrollView"))result.add("fillViewport");
        if(tag.equals("AnalogClock"))result.addAll(names("dialTint dialTintMode hand_hourTint hand_hourTintMode hand_minuteTint hand_minuteTintMode hand_secondTint hand_secondTintMode timeZone"));
        if(tag.equals("GestureOverlayView"))result.addAll(names("eventsInterceptionEnabled fadeEnabled fadeOffset gestureColor uncertainGestureColor gestureStrokeAngleThreshold gestureStrokeLengthThreshold gestureStrokeSquarenessThreshold gestureStrokeType gestureStrokeWidth orientation"));
        if(tag.equals("CalendarView"))result.addAll(names("firstDayOfWeek minDate maxDate focusedMonthDateColor selectedWeekBackgroundColor showWeekNumber shownWeekCount unfocusedMonthDateColor weekNumberColor weekSeparatorLineColor"));
        if(tag.equals("Chronometer"))result.addAll(names("countDown format"));
        if(tag.equals("TextClock"))result.addAll(names("format12Hour format24Hour timeZone"));
        if(tag.equals("Spinner"))result.addAll(names("entries dropDownHorizontalOffset dropDownVerticalOffset dropDownWidth gravity popupBackground"));
        if(tag.equals("ListView")||tag.equals("GridView"))result.addAll(names("cacheColorHint choiceMode drawSelectorOnTop fastScrollEnabled listSelector smoothScrollbar stackFromBottom textFilterEnabled transcriptMode"));
        if(tag.equals("ListView"))result.addAll(names("entries divider dividerHeight footerDividersEnabled headerDividersEnabled"));
        if(tag.equals("GridView"))result.addAll(names("columnWidth gravity horizontalSpacing numColumns stretchMode verticalSpacing"));
        if(tag.equals("GridLayout"))result.addAll(names("alignmentMode columnCount columnOrderPreserved orientation rowCount rowOrderPreserved useDefaultMargins"));
        if(Arrays.asList("ViewAnimator","ViewSwitcher","TextSwitcher","ImageSwitcher","ViewFlipper").contains(tag))result.addAll(names("animateFirstView measureAllChildren"));
        if(tag.equals("ViewFlipper"))result.addAll(names("autoStart flipInterval"));
        return result;
    }
    static List<String> choices(String name){
        if(names("clipToOutline contextClickable defaultFocusHighlightEnabled duplicateParentState fadeScrollbars filterTouchesWhenObscured animateLayoutChanges clipChildren clipToPadding baselineAligned measureWithLargestChild measureAllChildren fillViewport columnOrderPreserved rowOrderPreserved useDefaultMargins singleLine showText splitTrack isIndicator baselineAlignBottom cropToPadding").contains(name))return Arrays.asList("true","false");
        switch(name){
            case "linksClickable":return Arrays.asList("true","false");
            case "choiceMode":return Arrays.asList("none","singleChoice","multipleChoice","multipleChoiceModal");
            case "transcriptMode":return Arrays.asList("disabled","normal","alwaysScroll");
            case "stretchMode":return Arrays.asList("none","spacingWidth","columnWidth","spacingWidthUniform");
            case "numColumns":return Arrays.asList("auto_fit","1","2","3","4");
            case "drawSelectorOnTop":case "fastScrollEnabled":case "smoothScrollbar":case "stackFromBottom":case "textFilterEnabled":case "footerDividersEnabled":case "headerDividersEnabled":return Arrays.asList("true","false");
            case "gestureStrokeType":return Arrays.asList("single","multiple");
            case "firstDayOfWeek":return Arrays.asList("1","2","3","4","5","6","7");
            case "shownWeekCount":return Arrays.asList("4","5","6");
            case "eventsInterceptionEnabled":case "fadeEnabled":
            case "showWeekNumber":
            case "countDown":return Arrays.asList("true","false");
            case "timeZone":return Arrays.asList("UTC","Asia/Shanghai","Europe/London","America/New_York");
            case "autoLink":return Arrays.asList("none","web","email","phone","map","all","web|email");
            case "marqueeRepeatLimit":return Arrays.asList("marquee_forever","0","1","3");
            case "autoStart":case "animateFirstView":return Arrays.asList("true","false");
            case "dialTintMode":case "hand_hourTintMode":case "hand_minuteTintMode":case "hand_secondTintMode":
            case "tintMode":case "checkMarkTintMode":return Arrays.asList("src_in","src_atop","src_over","multiply","screen","add");
            case "ellipsize":return Arrays.asList("none","start","middle","end","marquee");
            case "drawingCacheQuality":return Arrays.asList("auto","high","low");
            case "textAlignment":return Arrays.asList("inherit","gravity","center","textStart","textEnd","viewStart","viewEnd");
            case "textDirection":return Arrays.asList("inherit","firstStrong","anyRtl","ltr","rtl","locale","firstStrongLtr","firstStrongRtl");
            case "descendantFocusability":return Arrays.asList("beforeDescendants","afterDescendants","blocksDescendants");
            case "layoutMode":return Arrays.asList("clipBounds","opticalBounds");
            case "alignmentMode":return Arrays.asList("alignBounds","alignMargins");
            default:return null;
        }
    }
    private IdeLayoutWidgets(){}
}
