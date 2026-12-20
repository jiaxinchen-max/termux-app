package com.termux.floatingime;

interface PinyinDecoder extends AutoCloseable {
    final class State {
        final int count, fixed, syllables, decoded, consumed;
        final String best;
        State(int count, int fixed, int syllables, int decoded, int consumed, String best) {
            this.count=count; this.fixed=fixed; this.syllables=syllables;
            this.decoded=decoded; this.consumed=consumed; this.best=best;
        }
    }
    State search(String input);
    State choose(int index);
    String candidate(int index);
    default String[] spellings() { return new String[0]; }
    @Override void close();
}
