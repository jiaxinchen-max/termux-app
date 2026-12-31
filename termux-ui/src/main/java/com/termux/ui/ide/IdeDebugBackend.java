package com.termux.ui.ide;

import java.util.*;

/** Results are bounded flat rows. Both native MI and JDI use the same UI contract. */
public interface IdeDebugBackend extends AutoCloseable {
    interface Listener { void event(String name,List<String> arguments); }
    List<String> call(String method,String... arguments) throws Exception;
    default boolean canPause() { return true; }
    @Override void close();
}
