package com.termux.x11;

import static android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC;
import static android.view.KeyEvent.KEYCODE_BACK;
import static java.nio.charset.StandardCharsets.UTF_8;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.opengl.GLES20;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.text.Editable;
import android.text.InputType;
import android.util.AttributeSet;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.CompletionInfo;
import android.view.inputmethod.CorrectionInfo;
import android.view.inputmethod.CursorAnchorInfo;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.HandwritingGesture;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputContentInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.PreviewableHandwritingGesture;
import android.view.inputmethod.SurroundingText;
import android.view.inputmethod.TextAttribute;
import android.view.inputmethod.TextBoundsInfoResult;
import android.view.inputmethod.TextSnapshot;

import androidx.annotation.Keep;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.math.MathUtils;

import com.termux.x11.controller.core.CursorLocker;
import com.termux.x11.controller.winhandler.WinHandler;
import com.termux.x11.controller.xserver.InputDeviceManager;
import com.termux.x11.controller.xserver.Keyboard;
import com.termux.x11.controller.xserver.Pointer;
import com.termux.x11.controller.xserver.XKeycode;
import com.termux.x11.input.InputStub;
import com.termux.x11.input.TouchInputHandler;

import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.regex.PatternSyntaxException;

import dalvik.annotation.optimization.CriticalNative;
import dalvik.annotation.optimization.FastNative;
class InputConnectionWrapper implements InputConnection {
    private static final String TAG = "InputConnectionWrapper";
    private final InputConnection wrapped;

    public InputConnectionWrapper(InputConnection wrapped) {
        this.wrapped = wrapped;
    }

    @Override
    public CharSequence getTextBeforeCursor(int n, int flags) {
        Log.d(TAG, "getTextBeforeCursor(" + n + ", " + flags + ")");
        return wrapped.getTextBeforeCursor(n, flags);
    }

    @Override
    public CharSequence getTextAfterCursor(int n, int flags) {
        Log.d(TAG, "getTextAfterCursor(" + n + ", " + flags + ")");
        return wrapped.getTextAfterCursor(n, flags);
    }

    @Override
    public CharSequence getSelectedText(int flags) {
        Log.d(TAG, "getSelectedText(" + flags + ")");
        return wrapped.getSelectedText(flags);
    }

    @Override
    public SurroundingText getSurroundingText(int beforeLength, int afterLength, int flags) {
        Log.d(TAG, "getSurroundingText(" + beforeLength + ", " + afterLength + ", " + flags + ")");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return wrapped.getSurroundingText(beforeLength, afterLength, flags);
        } else return null;
    }

    @Override
    public int getCursorCapsMode(int reqModes) {
        Log.d(TAG, "getCursorCapsMode(" + reqModes + ")");
        return wrapped.getCursorCapsMode(reqModes);
    }

    @Override
    public ExtractedText getExtractedText(ExtractedTextRequest request, int flags) {
        Log.d(TAG, "getExtractedText(" + request + ", " + flags + ")");
        return wrapped.getExtractedText(request, flags);
    }

    @Override
    public boolean deleteSurroundingText(int beforeLength, int afterLength) {
        Log.d(TAG, "deleteSurroundingText(" + beforeLength + ", " + afterLength + ")");
        return wrapped.deleteSurroundingText(beforeLength, afterLength);
    }

    @Override
    public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
        Log.d(TAG, "deleteSurroundingTextInCodePoints(" + beforeLength + ", " + afterLength + ")");
        return wrapped.deleteSurroundingTextInCodePoints(beforeLength, afterLength);
    }

    @Override
    public boolean setComposingText(CharSequence text, int newCursorPosition) {
        Log.d(TAG, "setComposingText(" + text + ", " + newCursorPosition + ")");
        return wrapped.setComposingText(text, newCursorPosition);
    }

    @Override
    public boolean setComposingText(@NonNull CharSequence text, int newCursorPosition, TextAttribute textAttribute) {
        Log.d(TAG, "setComposingText(" + text + ", " + newCursorPosition + ", " + textAttribute + ")");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return wrapped.setComposingText(text, newCursorPosition, textAttribute);
        } else return false;
    }

    @Override
    public boolean setComposingRegion(int start, int end) {
        Log.d(TAG, "setComposingRegion(" + start + ", " + end + ")");
        return wrapped.setComposingRegion(start, end);
    }

    @Override
    public boolean setComposingRegion(int start, int end, TextAttribute textAttribute) {
        Log.d(TAG, "setComposingRegion(" + start + ", " + end + ", " + textAttribute + ")");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return wrapped.setComposingRegion(start, end, textAttribute);
        } else return false;
    }

    @Override
    public boolean finishComposingText() {
        Log.d(TAG, "finishComposingText()");
        return wrapped.finishComposingText();
    }

    @Override
    public boolean commitText(CharSequence text, int newCursorPosition) {
        Log.d(TAG, "commitText(" + text + ", " + newCursorPosition + ")");
        return wrapped.commitText(text, newCursorPosition);
    }

    @Override
    public boolean commitText(@NonNull CharSequence text, int newCursorPosition, TextAttribute textAttribute) {
        Log.d(TAG, "commitText(" + text + ", " + newCursorPosition + ", " + textAttribute + ")");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return wrapped.commitText(text, newCursorPosition, textAttribute);
        } else return false;
    }

    @Override
    public boolean commitCompletion(CompletionInfo text) {
        Log.d(TAG, "commitCompletion(" + text + ")");
        return wrapped.commitCompletion(text);
    }

    @Override
    public boolean commitCorrection(CorrectionInfo correctionInfo) {
        Log.d(TAG, "commitCorrection(" + correctionInfo + ")");
        return wrapped.commitCorrection(correctionInfo);
    }

    @Override
    public boolean setSelection(int start, int end) {
        Log.d(TAG, "setSelection(" + start + ", " + end + ")");
        return wrapped.setSelection(start, end);
    }

    @Override
    public boolean performEditorAction(int editorAction) {
        Log.d(TAG, "performEditorAction(" + editorAction + ")");
        return wrapped.performEditorAction(editorAction);
    }

    @Override
    public boolean performContextMenuAction(int id) {
        Log.d(TAG, "performContextMenuAction(" + id + ")");
        return wrapped.performContextMenuAction(id);
    }

    @Override
    public boolean beginBatchEdit() {
        Log.d(TAG, "beginBatchEdit()");
        return wrapped.beginBatchEdit();
    }

    @Override
    public boolean endBatchEdit() {
        Log.d(TAG, "endBatchEdit()");
        return wrapped.endBatchEdit();
    }

    @Override
    public boolean sendKeyEvent(KeyEvent event) {
        Log.d(TAG, "sendKeyEvent(" + event + ")");
        return wrapped.sendKeyEvent(event);
    }

    @Override
    public boolean clearMetaKeyStates(int states) {
        Log.d(TAG, "clearMetaKeyStates(" + states + ")");
        return wrapped.clearMetaKeyStates(states);
    }

    @Override
    public boolean reportFullscreenMode(boolean enabled) {
        Log.d(TAG, "reportFullscreenMode(" + enabled + ")");
        return wrapped.reportFullscreenMode(enabled);
    }

    @Override
    public boolean performSpellCheck() {
        Log.d(TAG, "performSpellCheck()");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return wrapped.performSpellCheck();
        } else return false;
    }

    @Override
    public boolean performPrivateCommand(String action, Bundle data) {
        Log.d(TAG, "performPrivateCommand(" + action + ", " + data + ")");
        return wrapped.performPrivateCommand(action, data);
    }

    @Override
    public void performHandwritingGesture(@NonNull HandwritingGesture gesture, Executor executor, IntConsumer consumer) {
        Log.d(TAG, "performHandwritingGesture(" + gesture + ", " + executor + ", " + consumer + ")");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            wrapped.performHandwritingGesture(gesture, executor, consumer);
        }
    }

    @Override
    public boolean previewHandwritingGesture(@NonNull PreviewableHandwritingGesture gesture, CancellationSignal cancellationSignal) {
        Log.d(TAG, "previewHandwritingGesture(" + gesture + ", " + cancellationSignal + ")");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return wrapped.previewHandwritingGesture(gesture, cancellationSignal);
        } else return false;
    }

    @Override
    public boolean requestCursorUpdates(int cursorUpdateMode) {
        Log.d(TAG, "requestCursorUpdates(" + cursorUpdateMode + ")");
        return wrapped.requestCursorUpdates(cursorUpdateMode);
    }

    @Override
    public boolean requestCursorUpdates(int cursorUpdateMode, int cursorUpdateFilter) {
        Log.d(TAG, "requestCursorUpdates(" + cursorUpdateMode + ", " + cursorUpdateFilter + ")");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return wrapped.requestCursorUpdates(cursorUpdateMode, cursorUpdateFilter);
        } else return false;
    }

    @Override
    public void requestTextBoundsInfo(@NonNull RectF bounds, @NonNull Executor executor, @NonNull Consumer<TextBoundsInfoResult> consumer) {
        Log.d(TAG, "requestTextBoundsInfo(" + bounds + ", " + executor + ", " + consumer + ")");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            wrapped.requestTextBoundsInfo(bounds, executor, consumer);
        }
    }

    @Override
    public Handler getHandler() {
        Log.d(TAG, "getHandler()");
        return wrapped.getHandler();
    }

    @Override
    public void closeConnection() {
        Log.d(TAG, "closeConnection()");
        wrapped.closeConnection();
    }

    @Override
    public boolean commitContent(@NonNull InputContentInfo inputContentInfo, int flags, Bundle opts) {
        Log.d(TAG, "commitContent(" + inputContentInfo + ", " + flags + ", " + opts + ")");
        return wrapped.commitContent(inputContentInfo, flags, opts);
    }

    @Override
    public boolean setImeConsumesInput(boolean imeConsumesInput) {
        Log.d(TAG, "setImeConsumesInput(" + imeConsumesInput + ")");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return wrapped.setImeConsumesInput(imeConsumesInput);
        } else return false;
    }

    @Override
    public TextSnapshot takeSnapshot() {
        Log.d(TAG, "takeSnapshot()");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return wrapped.takeSnapshot();
        } else return null;
    }

    @Override
    public boolean replaceText(int start,
                               int end,
                               @NonNull CharSequence text,
                               int newCursorPosition,
                               TextAttribute textAttribute) {
        Log.d(TAG, "replaceText(" + start + ", " + end + ", " + text + ", " + newCursorPosition + ", " + textAttribute + ")");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return wrapped.replaceText(start, end, text, newCursorPosition, textAttribute);
        } else return false;
    }
}

@Keep
@SuppressLint("WrongConstant")
@SuppressWarnings("deprecation")
public class LorieView extends SurfaceView implements InputStub {
    public final Keyboard keyboard = Keyboard.createKeyboard(this);
    public final Pointer pointer = new Pointer(this);
    final public InputDeviceManager inputDeviceManager = new InputDeviceManager(this);
    public ScreenInfo screenInfo;
    public CursorLocker cursorLocker;
    public WinHandler winHandler;

    public void setWinHandler(WinHandler handler) {
        this.winHandler = handler;
    }

    public WinHandler getWinHandler() {
        return winHandler;
    }


    public boolean isFullscreen() {
        return true;
    }

    public interface Callback {
        void changed(int surfaceWidth, int surfaceHeight, int screenWidth, int screenHeight);
    }

    interface PixelFormat {
        int BGRA_8888 = 5; // Stands for HAL_PIXEL_FORMAT_BGRA_8888
    }

    private ClipboardManager clipboard;
    private long lastClipboardTimestamp = System.currentTimeMillis();
    private static boolean clipboardSyncEnabled = false;
    private static boolean hardwareKbdScancodesWorkaround = false;
    // Each display starts fitted; another terminal/game must not leave this view zoomed in.
    private int rendererZoom = 100;
    private ProgramViewport programViewport;
    private final InputMethodManager mIMM = (InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
    private Callback mCallback;
    @Nullable
    private LorieViewRuntimeApi.LorieHost mLorieHost;
    private final Point p = new Point();
    private final Rect contentInsets = new Rect();
    private final Rect viewport = new Rect();
    private final java.util.Set<Integer> automationManualKeys = new java.util.HashSet<>();
    private boolean automationManualTouch;
    private int automationManualButtons;
    boolean automationManualBusy() { return automationManualTouch || automationManualButtons != 0 || !automationManualKeys.isEmpty(); }
    private void observeManualKey(KeyEvent event) {
        if(event.getAction()==KeyEvent.ACTION_DOWN)automationManualKeys.add(event.getKeyCode());
        if(event.getAction()==KeyEvent.ACTION_UP)automationManualKeys.remove(event.getKeyCode());
        invalidateAutomation();
    }
    private static long automationConnectionEpoch;
    static long automationConnectionEpoch() { return automationConnectionEpoch; }
    static void automationConnectionChanged() { automationConnectionEpoch++; }
    private long automationRevision;
    private int automationSourceWidth,automationSourceHeight;
    private Runnable automationInvalidation;
    void setAutomationInvalidation(Runnable observer) { automationInvalidation = observer; }
    void invalidateAutomation() {
        invalidatePresentation();
        if (automationInvalidation != null) automationInvalidation.run();
    }
    private void invalidatePresentation() {
        automationRevision++;
    }
    X11FrameGeometry automationGeometry() {
        Rect frame = getHolder().getSurfaceFrame();
        // The renderer uses view pixels. A fixed-size Surface must be reconfigured before input.
        if (frame.width() != getWidth() || frame.height() != getHeight())
            throw new IllegalStateException("X11 Surface is resizing; capture again");
        return new X11FrameGeometry(frame.width(), frame.height(), p.x, p.y,
            viewport.left, viewport.top, viewport.width(), viewport.height(), automationRevision);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN)automationManualTouch=true;
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)automationManualTouch=false;
        automationManualButtons=event.getButtonState();
        invalidateAutomation(); return super.dispatchTouchEvent(event);
    }
    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        // Android also synthesizes hover enter/exit when a host View is shown or hidden.
        // Those presentation transitions are not manual movement in the X11 root.
        if(event.getActionMasked()!=MotionEvent.ACTION_HOVER_ENTER&&event.getActionMasked()!=MotionEvent.ACTION_HOVER_EXIT) {
            automationManualButtons=event.getButtonState();
            invalidateAutomation();
        }
        return super.dispatchGenericMotionEvent(event);
    }
    private EmbeddedViewport embeddedViewport;
    private int embeddedX, embeddedY;

    public void setEmbeddedViewport(boolean fit, int x, int y) {
        if (embeddedViewport == null) embeddedViewport = new EmbeddedViewport();
        embeddedViewport.fit = fit;
        embeddedX = x; embeddedY = y;
        updateViewport();
    }

    public void releaseEmbeddedInput() {
        automationManualKeys.clear();automationManualTouch=false;automationManualButtons=0;
        for (int code = 0; code < 256; code++) keyboard.setKeyRelease((byte)code);
        for (com.termux.x11.controller.xserver.Pointer.Button button : com.termux.x11.controller.xserver.Pointer.Button.values())
            if (pointer.isButtonPressed(button)) pointer.setButton(button, false);
    }
    boolean commitedText = false;
    private final InputConnection mConnection = new InputConnectionWrapper(new BaseInputConnection(this, false) {
        private CharSequence currentComposingText = null;

        // We can not inspect X windows and get currently edited text
        // or even check if currently focused element in window is editable.
        @Override public Editable getEditable() {
            return null;
        }
        // Keeps track of nested begin/end batch edit to ensure this connection always has a
        // balanced impact on its associated TextView.
        // A negative value means that this connection has been finished by the InputMethodManager.
        private int mBatchEditNesting = 0;
        @Override
        public boolean beginBatchEdit() {
            synchronized (this) {
                if (mBatchEditNesting >= 0) {
                    mBatchEditNesting++;
                    if (mBatchEditNesting == 1) {
                        resetCursorPosition = false;
                        requestedPos = -1;
                    }
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean endBatchEdit() {
            synchronized (this) {
                if (mBatchEditNesting > 0) {
                    // When the connection is reset by the InputMethodManager and reportFinish
                    // is called, some endBatchEdit calls may still be asynchronously received from the
                    // IME. Do not take these into account, thus ensuring that this IC's final
                    // contribution to mTextView's nested batch edit count is zero.
                    mBatchEditNesting--;
                    if (mBatchEditNesting == 0) {
                        sendCursorPosition();
                        requestedPos = -1;
                    }
                    return mBatchEditNesting > 0;
                }
            }
            return false;
        }

        // Needed to trace current fake cursor position.
        int currentPos = 1, requestedPos;
        boolean resetCursorPosition;
        void sendCursorPosition() {
            if (resetCursorPosition) {
                mIMM.updateSelection(LorieView.this, -1, -1, -1, -1);
                currentPos = 1;
            }
            mIMM.updateSelection(LorieView.this, currentPos, currentPos, -1, -1);
            Log.d("InputConnectionWrapper", "SENDING CURSOR POS " + currentPos);
        }

        // Needed to send arrow keys with IME's cursor control feature
        // Also gboard's word suggestions behave weird if there is no whitespace before cursor
        // and it always tries to remove whitespace after word so we put there ASCII letter.
        // Gboard stops suggesting words if it sees period after cursor.
        // Also in the case of whitespace it tries to remove it with `deleteSurroundingText`
        // so we can not use it here.
        @Override public CharSequence getTextBeforeCursor(int length, int flags) { return " "; }
        @Override public CharSequence getTextAfterCursor(int length, int flags) { return " "; }
        @Override public boolean setComposingRegion(int start, int end) { return true; }

        @Override
        public SurroundingText getSurroundingText(int beforeLength, int afterLength, int flags) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                return new SurroundingText(beforeLength == 0 || afterLength == 0 ? " " : "  ", 1, 1, -1);
            else
                return null;
        }

        void sendKey(int k) {
            LorieView.this.sendKeyEvent(0, k, true);
            LorieView.this.sendKeyEvent(0, k, false);
        }

        @Override public boolean deleteSurroundingText(int beforeLength, int afterLength) {
            invalidateAutomation();
            if (requestedPos != -1 && requestedPos > currentPos && beforeLength > 0) {
                // sometimes gboard sees following whitespace and wants to remove it.
                // but we do not want to send backspace key events
                // because the whitespace is fake, it is required for cursor control
                requestedPos -= beforeLength;
                return true;
            }

            if (beforeLength == 1 && mBatchEditNesting > 0) {
                // in the case if this code was called between beginBatchEdit and endBatchEdit
                // most likely it was triggered by backspace key.
                // In the case of physical backspace we should cancel pending physical release
                keyReleaseHandler.removeMessages(KeyEvent.KEYCODE_DEL);
            }

            for (int i=0; i<beforeLength; i++)
                sendKey(KeyEvent.KEYCODE_DEL);
            for (int i=0; i<afterLength; i++)
                sendKey(KeyEvent.KEYCODE_FORWARD_DEL);

            currentPos -= beforeLength;
            if (currentPos <= 1)
                resetCursorPosition = true;

            return true;
        }

        /**
         * X server itself does not provide any way to compose text.
         * But we can simply send text we want and erase it in the case if user does not need it.
         *
         * @noinspection SameReturnValue*/
        boolean replaceText(CharSequence newText, boolean reuse) {
            invalidateAutomation();
            int oldLen = currentComposingText != null ? currentComposingText.length() : 0;
            int newLen = newText != null ? newText.length() : 0;
            if (oldLen > 0 && newLen > 0 && (currentComposingText.toString().startsWith(newText.toString())
                || newText.toString().startsWith(currentComposingText.toString()))) {
                for (int i=0; i < oldLen - newLen; i++)
                    sendKey(KeyEvent.KEYCODE_DEL);
                for (int i=oldLen; i<newLen; i++)
                    sendTextEvent(String.valueOf(newText.charAt(i)).getBytes(UTF_8));
            } else {
                for (int i = 0; i < oldLen; i++)
                    sendKey(KeyEvent.KEYCODE_DEL);
                if (newText != null)
                    sendTextEvent(newText.toString().getBytes(UTF_8));
            }

            currentComposingText = reuse ? newText : null;

            LorieViewRuntimeApi.LorieHost host = getLorieHost();
            if (host.shouldUseTermuxExtraKeysBarBehaviour())
                host.unsetExtraKeysSpecialKeys();
            commitedText = true;
            return true;
        }

        public boolean setSelection(int start, int end) {
            // Samsung keyboard moves cursor by sending DPAD directional key events.
            // Gboard invokes `setSelection`. We should handle both ways.
            if (mBatchEditNesting == 0) { // outside of batchedit so most likely cursor control
                if (start == end) {
                    if (start < 1)
                        sendKey(KeyEvent.KEYCODE_DPAD_LEFT);
                    else if (start > 1)
                        sendKey(KeyEvent.KEYCODE_DPAD_RIGHT);
                }

                mIMM.updateSelection(LorieView.this, -1, -1, -1, -1);
                mIMM.updateSelection(LorieView.this, 1, 1, -1, -1);
                currentPos = 1;
            } else if (mBatchEditNesting > 0){
                // Most likely gboard following whitespace and wants to remove it
                if (start == end && start > currentPos)
                    requestedPos = start;
            }
            return true;
        }

        @Override public boolean setComposingText(CharSequence text, int newCursorPosition) {
            return replaceText(text, true);
        }

        @Override
        public boolean commitText(CharSequence text, int newPos) {
            Log.d("InputConnectionWrapper", newPos + " - 1 + " + currentPos + " + " + text.length());
            Log.d("InputConnectionWrapper", "OLD " + currentPos + " NEW " + Math.max(1, newPos - 1 + currentPos + text.length()) + " mBatchEditNesting " + mBatchEditNesting);
            if (newPos > 0)
                currentPos = Math.max(1, newPos - 1 + currentPos + text.length());
            else
                resetCursorPosition = true;
            if (mBatchEditNesting == 0)
                // beginBatchEdit was not called so it will not be reported otherwise
                sendCursorPosition();

            return replaceText(text, false);
        }

        @Override
        public boolean finishComposingText() {
            // We do not implement real composing, so no need to finish it.
            currentComposingText = null;
            return true;
        }

        @Override
        public boolean sendKeyEvent(KeyEvent event) {
            return LorieView.this.dispatchKeyEvent(event);
        }

        @Override
        public boolean requestCursorUpdates(int cursorUpdateMode) {
            mIMM.updateCursorAnchorInfo(LorieView.this, new CursorAnchorInfo.Builder()
                .setComposingText(-1, null)
                .setSelectionRange(currentPos, currentPos)
                .build());
            return true;
        }

        @Override
        public boolean requestCursorUpdates(int cursorUpdateMode, int cursorUpdateFilter) {
            return requestCursorUpdates(cursorUpdateMode);
        }
    });
    private final SurfaceHolder.Callback mSurfaceCallback = new SurfaceHolder.Callback() {
        @Override public void surfaceCreated(@NonNull SurfaceHolder holder) {
            invalidatePresentation();
            holder.setFormat(PixelFormat.BGRA_8888);
        }

        @Override public void surfaceChanged(@NonNull SurfaceHolder holder, int f, int width, int height) {
            invalidatePresentation();
            if (!isActiveDisplay()) return;
            LorieView.this.surfaceChanged(holder.getSurface());
            width = getMeasuredWidth();
            height = getMeasuredHeight();

            Log.d("SurfaceChangedListener", "Surface was changed: " + width + "x" + height);
            updateViewport();
        }

        @Override public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
            invalidatePresentation();
            if (isActiveDisplay()) LorieView.this.surfaceChanged(null);
        }
    };

    public LorieView(Context context) {
        super(context);
        init();
    }

    public LorieView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public LorieView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    @SuppressWarnings("unused")
    public LorieView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        init();
    }

    private void init() {
        getHolder().addCallback(mSurfaceCallback);
        clipboard = (ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        nativeInit();
        screenInfo = new ScreenInfo(this);
        cursorLocker = new CursorLocker(this);
    }

    public void setCallback(Callback callback) {
        mCallback = callback;
        triggerCallback();
    }

    public void clearCallback() {
        mCallback = null;
    }

    public void setLorieHost(@Nullable LorieViewRuntimeApi.LorieHost host) {
        mLorieHost = host;
    }

    public void regenerate() {
        Callback callback = mCallback;
        mCallback = null;
        getHolder().setFormat(android.graphics.PixelFormat.RGBA_8888);
        mCallback = callback;

        triggerCallback();
    }

    public void triggerCallback() {
        setFocusable(true);
        setFocusableInTouchMode(true);
        requestFocus();

        setBackground(new ColorDrawable(Color.TRANSPARENT) {
            public boolean isStateful() {
                return true;
            }

            public boolean hasFocusStateSpecified() {
                return true;
            }
        });
        updateViewport();
    }

    private Activity getActivity() {
        Context context = getContext();
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) {
                return (Activity) context;
            }
            context = ((ContextWrapper) context).getBaseContext();
        }

        throw new NullPointerException();
    }

    private LorieViewRuntimeApi.LorieHost getLorieHost() {
        if (mLorieHost != null)
            return mLorieHost;

        Activity activity = getActivity();
        if (activity instanceof LorieViewRuntimeApi.LorieHost)
            return (LorieViewRuntimeApi.LorieHost) activity;
        throw new IllegalStateException("LorieView requires an LorieViewRuntimeApi.LorieHost");
    }

    private boolean hasLorieHost() {
        if (mLorieHost != null)
            return true;

        try {
            return getActivity() instanceof LorieViewRuntimeApi.LorieHost;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean isActiveDisplay() {
        return hasLorieHost() && getLorieHost().isActiveX11Display();
    }

    void getDimensionsFromSettings(int width, int height) {
        Prefs prefs = getLorieHost().getX11Prefs();
        int w = width;
        int h = height;
        switch(prefs.displayResolutionMode.get()) {
            case "scaled": {
                int scale = prefs.displayScale.get();
                w = width * 100 / scale;
                h = height * 100 / scale;
                break;
            }
            case "exact": {
                String[] resolution = prefs.displayResolutionExact.get().split("x");
                w = Integer.parseInt(resolution[0]);
                h = Integer.parseInt(resolution[1]);
                break;
            }
            case "custom": {
                try {
                    String[] resolution = prefs.displayResolutionCustom.get().split("x");
                    w = Integer.parseInt(resolution[0]);
                    h = Integer.parseInt(resolution[1]);
                } catch (NumberFormatException | PatternSyntaxException ignored) {
                    w = 1280;
                    h = 1024;
                }
                break;
            }
        }

        if (prefs.adjustResolution.get() && ((width < height && w > h) || (width > height && w < h))) {
            p.set(h, w);
            screenInfo.screenWidth = (short) h;
            screenInfo.screenHeight = (short) w;
        }
        else {
            p.set(w, h);
            screenInfo.screenWidth = (short) w;
            screenInfo.screenHeight = (short) h;
        }
    }

    public void setContentInsets(int left, int top, int right, int bottom) {
        if (contentInsets.left == left && contentInsets.top == top && contentInsets.right == right && contentInsets.bottom == bottom)
            return;

        contentInsets.set(left, top, right, bottom);
        updateViewport();
    }

    /** Called on the UI thread by this runtime's Wine bridge; null restores the whole desktop. */
    public void setProgramViewport(ProgramViewport value) {
        if (value!=null && p.x>0 && p.y>0 && !value.matchesRoot(p.x,p.y)) return;
        if (programViewport==null ? value==null : programViewport.sameGeometry(value)) return;
        programViewport=value;
        updateViewport();
    }

    private void updateViewport() {
        if (mCallback == null || !isActiveDisplay())
            return;

        Prefs prefs = getLorieHost().getX11Prefs();
        int surfaceW = getMeasuredWidth();
        int surfaceH = getMeasuredHeight();
        int availableLeft = contentInsets.left;
        int availableTop = contentInsets.top;
        int availableW = Math.max(0, surfaceW - contentInsets.left - contentInsets.right);
        int availableH = Math.max(0, surfaceH - contentInsets.top - contentInsets.bottom);

        if (availableW == 0 || availableH == 0)
            return;

        getDimensionsFromSettings(availableW, availableH);

        if (p.x <= 0 || p.y <= 0)
            return;

        int drawW = availableW;
        int drawH = availableH;

        if (!prefs.displayStretch.get()) {
            if (drawW > drawH * p.x / p.y)
                drawW = drawH * p.x / p.y;
            else
                drawH = drawW * p.y / p.x;
        }

        float viewportScale = cursorLocker != null ? cursorLocker.getViewportScale() : 1.0f;
        if (viewportScale > 1.0f) {
            drawW = Math.round(drawW * viewportScale);
            drawH = Math.round(drawH * viewportScale);
        }

        int panX = 0;
        int panY = 0;
        int baseLeft = availableLeft + (availableW - drawW) / 2;
        int baseTop = availableTop + (availableH - drawH) / 2;
        if (embeddedViewport == null && cursorLocker != null && cursorLocker.isEnabled()) {
            float visibleCenterX = availableLeft + availableW / 2.0f;
            float visibleCenterY = availableTop + availableH / 2.0f;
            int minPanX = (int) Math.ceil(visibleCenterX - drawW - baseLeft);
            int maxPanX = (int) Math.floor(visibleCenterX - baseLeft);
            int minPanY = (int) Math.ceil(visibleCenterY - drawH - baseTop);
            int maxPanY = (int) Math.floor(visibleCenterY - baseTop);
            cursorLocker.clampPan(minPanX, maxPanX, minPanY, maxPanY);
            panX = cursorLocker.getPanX();
            panY = cursorLocker.getPanY();
        }

        int left = baseLeft + panX;
        int top = baseTop + panY;
        if (embeddedViewport != null) {
            embeddedViewport.source(p.x, p.y);
            embeddedViewport.resize(availableW, availableH);
            embeddedViewport.scroll(embeddedX, embeddedY);
            drawW = embeddedViewport.drawWidth(); drawH = embeddedViewport.drawHeight();
            left = availableLeft + embeddedViewport.left(); top = availableTop + embeddedViewport.top();
        }

        Rect programFit=embeddedViewport==null && programViewport!=null
            ? programViewport.fit(availableLeft,availableTop,availableW,availableH,p.x,p.y,rendererZoom) : null;
        if (programFit!=null) {
            left=programFit.left; top=programFit.top;
            drawW=programFit.width(); drawH=programFit.height();
        }

        if (automationSourceWidth != p.x || automationSourceHeight != p.y || viewport.left != left || viewport.top != top || viewport.width() != drawW || viewport.height() != drawH)
            invalidatePresentation();
        automationSourceWidth=p.x;automationSourceHeight=p.y;
        viewport.set(left, top, left + drawW, top + drawH);
        String geometry = "surface=" + surfaceW + "x" + surfaceH
            + " source=" + p.x + "x" + p.y + " viewport=" + viewport.toShortString();
        if (!geometry.equals(lastLoggedGeometry)) {
            Log.i("X11DisplayGeometry", geometry);
            lastLoggedGeometry = geometry;
        }
        screenInfo.handleViewportChanged(viewport.left, viewport.top, viewport.width(), viewport.height(), p.x, p.y);
        // The native renderer is shared by the exclusive display owner. Embedded zoom is
        // already represented by this instance viewport; preserve the legacy preference.
        setRendererZoom(embeddedViewport == null && programFit==null ? rendererZoom : 100);
        setViewport(viewport.left, viewport.top, viewport.width(), viewport.height(), p.x, p.y);
        if (programFit==null && embeddedViewport == null && cursorLocker != null && cursorLocker.isEnabled())
            movePointerToVisibleCenter();
        mCallback.changed(availableW, availableH, p.x, p.y);
    }

    public void refreshViewport() {
        updateViewport();
    }

    private String lastLoggedGeometry;

    /** Reclaim an existing Surface after returning from another embedded X11 host. */
    public void refreshDisplaySurface() {
        if (!isActiveDisplay()) return;
        Surface surface = getHolder().getSurface();
        if (surface != null && surface.isValid()) surfaceChanged(surface);
        updateViewport();
    }

    void releaseDisplaySurface() {
        invalidatePresentation();
        if (isActiveDisplay()) surfaceChanged(null);
    }

    private void movePointerToVisibleCenter() {
        int availableW = Math.max(0, getMeasuredWidth() - contentInsets.left - contentInsets.right);
        int availableH = Math.max(0, getMeasuredHeight() - contentInsets.top - contentInsets.bottom);
        if (availableW == 0 || availableH == 0 || screenInfo.imageWidth <= 0 || screenInfo.imageHeight <= 0)
            return;

        float visibleCenterX = contentInsets.left + availableW / 2.0f;
        float visibleCenterY = contentInsets.top + availableH / 2.0f;
        float x = (visibleCenterX - screenInfo.offsetX) * screenInfo.scale.x;
        float y = (visibleCenterY - screenInfo.offsetY) * screenInfo.scale.y;
        x = Math.max(0, Math.min(x, screenInfo.screenWidth - 1));
        y = Math.max(0, Math.min(y, screenInfo.screenHeight - 1));
        sendMouseEvent(x, y, BUTTON_UNDEFINED, false, false);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        updateViewport();
    }

    @Override
    public void sendMouseWheelEvent(float deltaX, float deltaY) {
        sendMouseEvent(deltaX, deltaY, BUTTON_SCROLL, false, true);
    }

    static final Set<Integer> imeBuggyKeys = Set.of(
        KeyEvent.KEYCODE_DEL,
        KeyEvent.KEYCODE_CTRL_LEFT,
        KeyEvent.KEYCODE_CTRL_RIGHT,
        KeyEvent.KEYCODE_SHIFT_LEFT,
        KeyEvent.KEYCODE_SHIFT_RIGHT
    );

    Handler keyReleaseHandler = new Handler(Looper.getMainLooper()) {
        @Override public void handleMessage(Message msg) {
            if (msg.what != 0)
                sendKeyEvent(0, msg.what, false);
        }
    };

    @Override
    public boolean dispatchKeyEventPreIme(KeyEvent event) {
        observeManualKey(event);
        if (imeBuggyKeys.contains(event.getKeyCode())) {
            // IME does not handle/send events for some keys correctly correctly.
            // So we should send key release manually in the case if IME will not send it...
            // I.e. in the case of CTRL+Backspace IME does not send Backspace release event.
            int action = event.getAction();
            if (action == KeyEvent.ACTION_UP)
                keyReleaseHandler.sendEmptyMessageDelayed(event.getKeyCode(), 50);
        }

        if (hardwareKbdScancodesWorkaround)
            return false;

        return getLorieHost().handleKey(event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        observeManualKey(event);
        if (imeBuggyKeys.contains(event.getKeyCode())) {
            // remove messages we posted in dispatchKeyEventPreIme
            int action = event.getAction();
            if (action == KeyEvent.ACTION_UP)
                keyReleaseHandler.removeMessages(event.getKeyCode());
        }
        int k = event.getKeyCode();
        if (k == KEYCODE_BACK) {
            if (event.isFromSource(InputDevice.SOURCE_MOUSE) || event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE)) {
                if (event.getRepeatCount() != 0) // ignore auto-repeat
                    return true;
                if (event.getAction() == KeyEvent.ACTION_UP || event.getAction() == KeyEvent.ACTION_DOWN)
                    sendMouseEvent(-1, -1, InputStub.BUTTON_RIGHT, event.getAction() == KeyEvent.ACTION_DOWN, true);
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    ClipboardManager.OnPrimaryClipChangedListener clipboardListener = this::handleClipboardChange;

    public void reloadPreferences(Prefs p) {
        String filtering = p.displayFilteringMode.get();
        setFiltering("nearest".equals(filtering) ? GLES20.GL_NEAREST : GLES20.GL_LINEAR);
        updateViewport();
        hardwareKbdScancodesWorkaround = p.hardwareKbdScancodesWorkaround.get();
        clipboardSyncEnabled = p.clipboardEnable.get();
        setClipboardSyncEnabled(clipboardSyncEnabled, clipboardSyncEnabled);
        TouchInputHandler.refreshInputDevices(getLorieHost());
    }

    // It is used in native code
    static native long serverEventGeneration();

    void setClipboardText(String text) {
        if (!clipboardSyncEnabled) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("X11 clipboard", text));

        // Android does not send PrimaryClipChanged event to the window which posted event
        // But in the case we are owning focus and clipboard is unchanged it will be replaced by the same value on X server side.
        // Not cool in the case if user installed some clipboard manager, clipboard content will be doubled.
        lastClipboardTimestamp = System.currentTimeMillis() + 150;
    }

    /** @noinspection unused*/ // It is used in native code
    void requestClipboard() {
        if (!clipboardSyncEnabled) {
            sendClipboardEvent("".getBytes(UTF_8));
            return;
        }

        CharSequence clip = clipboard.getText();
        sendClipboardEvent((clip == null ? "" : clip.toString()).getBytes(UTF_8));
    }

    public void handleClipboardChange() {
        checkForClipboardChange();
    }

    public void checkForClipboardChange() {
        ClipDescription desc = clipboard.getPrimaryClipDescription();
        if (clipboardSyncEnabled && desc != null &&
            lastClipboardTimestamp < desc.getTimestamp() &&
            desc.getMimeTypeCount() == 1 &&
            (desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
                desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML))) {
            lastClipboardTimestamp = desc.getTimestamp();
            sendClipboardAnnounce();
            Log.d("CLIP", "sending clipboard announce");
        }
    }

//    @Override
//    public void onWindowFocusChanged(boolean hasFocus) {
//        super.onWindowFocusChanged(hasFocus);
//
//        requestFocus();
//
//        if (clipboardSyncEnabled && hasFocus) {
//            clipboard.addPrimaryClipChangedListener(clipboardListener);
//            checkForClipboardChange();
//        } else
//            clipboard.removePrimaryClipChangedListener(clipboardListener);
//
//        TouchInputHandler.refreshInputDevices();
//    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        if (getLorieHost().getX11Prefs().enforceCharBasedInput.get())
            outAttrs.inputType = InputType.TYPE_NULL;
        else
            outAttrs.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_NORMAL;
        outAttrs.actionLabel = "↵";
        // Note that IME_ACTION_NONE cannot be used as that makes it impossible to input newlines using the on-screen
        // keyboard on Android TV (see https://github.com/termux/termux-app/issues/221).
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN;
        return mConnection;
    }

    /**
     * Unfortunately there is no direct way to focus inside X windows.
     * As a workaround we will reset IME on X window focus change and any user interaction
     * with LorieView except sending keys, text (Unicode) and mouse movements.
     * We must reset IME to get rid of pending composing, predictive text and other status related stuff.
     * It is called from native code, not from Java.
     * @noinspection unused
     */
    @Keep void resetIme() {
        if (!commitedText)
            return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            mIMM.invalidateInput(this);
        else
            mIMM.restartInput(this);
    }


    public void injectPointerMove(int x, int y) {
        pointer.moveTo(x, y);
    }

    public void injectPointerMoveDelta(int dx, int dy) {
        pointer.moveDelta(dx, dy);
    }

    public void injectPointerButtonPress(Pointer.Button buttonCode) {
        pointer.setButton(buttonCode, true);
    }

    public void injectPointerButtonRelease(Pointer.Button buttonCode) {
        pointer.setButton(buttonCode, false);
    }

    public void injectKeyPress(XKeycode xKeycode) {
        injectKeyPress(xKeycode, 0);
    }

    public void injectKeyPress(XKeycode xKeycode, int keysym) {
        keyboard.setKeyPress(xKeycode.id, keysym);
    }

    public void injectKeyRelease(XKeycode xKeycode) {
        keyboard.setKeyRelease(xKeycode.id);
    }

    public void injectText(String text) {
        if (text.isEmpty()) {
            return;
        }
        sendTextEvent(text.getBytes());
    }

    @Keep
    @SuppressWarnings("unused")
    private static void setRendererViewport(int viewportLeft, int viewportTop, int viewportWidth, int viewportHeight,
                                            float sourceLeft, float sourceTop, float sourceWidth, float sourceHeight) {
        // Called from renderer thread to report the current viewport and source region.
        // This is used to set up input coordinate transforms for zoom support.
        // When zooming, the renderer renders a cropped section of the source, and this
        // callback reports which section is visible so that touch inputs can be mapped correctly.
    }

    @Keep
    @SuppressWarnings("unused")
    private static void onRendererFramePresented() {
        LorieViewRuntimeRegistry registry = LorieViewRuntimeRegistry.getInstance();
        if (registry != null) registry.onFramePresented();
    }

    static native int[] captureRootNative(int maxEdge, long serial, long connection, boolean allowCompositor, java.util.concurrent.atomic.AtomicBoolean cancelled);
    static native long[] rootGeometryNative(boolean compositor);
    @FastNative private native void nativeInit();
    @FastNative private native void surfaceChanged(Surface surface);
    @FastNative private native void setFiltering(int filtering);
    @FastNative static native void connect(int fd);
    @CriticalNative
    static native boolean connected();
    @CriticalNative
    static native boolean xConnected();
    @FastNative public static native boolean killExternalServer(int signal);
    @FastNative static native void startLogcat(int fd);
    @FastNative static native void setClipboardSyncEnabled(boolean enabled, boolean ignored);
    @FastNative public native void sendClipboardAnnounce();
    @FastNative public native void sendClipboardEvent(byte[] text);
    @FastNative static native void sendWindowChange(int width, int height, int framerate, String name);
    @FastNative static native void setViewport(int x, int y, int width, int height, int expectedWidth, int expectedHeight);
    @FastNative private static native void setRendererZoom(int percent);
    @FastNative private static native long getRenderedFrameCount();

    /**
     * Cumulative number of frames the Lorie renderer has presented to the output surface since the
     * process started, or -1 when the native renderer is not available. Never reset; callers take
     * differences over time to get a presented-frame rate.
     */
    public static long renderedFrameCount() {
        try {
            return getRenderedFrameCount();
        } catch (UnsatisfiedLinkError notLoaded) {
            return -1L;
        }
    }

    public void adjustRendererZoom(int delta) {
        if (embeddedViewport != null) return;
        rendererZoom = MathUtils.clamp(rendererZoom + delta, 100, 400);
        if (programViewport!=null) updateViewport();
        else setRendererZoom(rendererZoom);
    }

    public void resetRendererZoom() {
        if (embeddedViewport != null) return;
        rendererZoom = 100;
        if (programViewport!=null) updateViewport();
        else setRendererZoom(rendererZoom);
    }
    @FastNative public native void sendMouseEvent(float x, float y, int whichButton, boolean buttonDown, boolean relative);
    @FastNative public native void sendTouchEvent(int action, int id, int x, int y);
    @FastNative public native void sendStylusEvent(float x, float y, int pressure, int tiltX, int tiltY, int orientation, int buttons, boolean eraser, boolean mouseMode, boolean proximity);
    @FastNative static public native void requestStylusEnabled(boolean enabled);
    public boolean sendKeyEvent(int scanCode, int keyCode, boolean keyDown) {
//        if (keyCode == 67)
//            new Exception().printStackTrace();
        return sendKeyEvent(scanCode, keyCode, keyDown, 0);
    }
    @FastNative public native boolean sendKeyEvent(int scanCode, int keyCode, boolean keyDown, int a);
    @FastNative public native void sendTextEvent(byte[] text);
    @CriticalNative public static native boolean requestConnection();

    static {
        System.loadLibrary("Xlorie");
    }
}
