package io.github.rosemoe.sora.widget;

/** Host bridge to the original Sora matcher; upstream source remains unchanged. UI-thread only. */
public final class IdeSearchMatches {
    private IdeSearchMatches() { }
    public static long[] copy(EditorSearcher searcher, String query, int type, boolean insensitive) {
        if (searcher.currentThread != null || searcher.lastResults == null
                || !query.equals(searcher.currentPattern) || searcher.searchOptions == null
                || searcher.searchOptions.type != type || searcher.searchOptions.caseInsensitive != insensitive) return null;
        long[] result = new long[searcher.lastResults.size()];
        for (int i = 0; i < result.length; i++) result[i] = searcher.lastResults.get(i);
        return result;
    }
}
