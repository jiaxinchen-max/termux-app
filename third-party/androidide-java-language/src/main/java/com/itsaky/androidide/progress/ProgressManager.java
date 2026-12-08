package com.itsaky.androidide.progress;
public final class ProgressManager {public static final class Companion {public static void abortIfCancelled(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Java diagnostics cancelled");}}}
