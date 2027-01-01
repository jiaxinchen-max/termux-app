package com.termux.ui.activity;

import android.graphics.Bitmap;
import android.os.Handler;
import com.termux.ui.ide.agent.IdeGuiToolError;
import com.termux.x11.X11Automation;
import com.termux.x11.X11SessionView;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** One-use screenshot and input state for a single bound Wine or desktop Agent. */
final class UiAgentGui {
    static final String SCREENSHOT_RECOVERY = "先用 ui_screenshot 重新观察，再按新图操作。";
    private static final int CAPTURE_EDGE = 1000;
    private final Handler main;
    private final boolean allowCompositor;
    private Frame latest;
    private boolean busy;

    UiAgentGui(Handler main, boolean allowCompositor) {
        this.main = main;
        this.allowCompositor = allowCompositor;
    }

    void invalidate() {
        latest = null;
    }

    CompletableFuture<JSONObject> execute(String tool, JSONObject args, String targetId, X11SessionView display,
            BooleanSupplier cancelled) throws Exception {
        if (busy) throw new IdeGuiToolError("input_busy", "正在处理画面或输入", "等待本次操作完成");
        if (display == null) throw new IdeGuiToolError("run_unavailable", "当前页面没有绑定的图形会话", "打开运行会话后重新连接");
        if ("ui_screenshot".equals(tool)) {
            invalidate();
            busy = true;
            return capture(display, targetId, CAPTURE_EDGE, cancelled)
                .handleAsync((image, error) -> error == null ? CompletableFuture.completedFuture(image)
                    : captureViewport(display, targetId, cancelled, error), main::post)
                .thenCompose(image -> image)
                .whenCompleteAsync((image, error) -> busy = false, main::post);
        }

        Frame input = latest;
        if (input == null || display != input.display || !input.id.equals(args.opt("frame_id")))
            throw new IdeGuiToolError("stale_frame", "截图所属会话已变化，或截图已失效或使用过", SCREENSHOT_RECOVERY);
        String invalid = input.token.invalidReason();
        if (invalid != null) {
            invalidate();
            throw new IdeGuiToolError(invalid, "截图已失效", SCREENSHOT_RECOVERY);
        }

        IdeGuiInput.Command command;
        try {
            JSONObject action = new JSONObject(args.toString());
            action.remove("target_id");
            if (!Arrays.asList("click", "double_click", "drag", "text", "key").contains(action.optString("action")))
                throw new IllegalArgumentException("未知 Wine／桌面输入动作");
            command = IdeGuiInput.parse(action, input.token.geometry, input.width, input.height);
        } catch (Exception error) {
            throw new IdeGuiToolError("invalid_input", error.getMessage(), "按当前截图及动作参数修正");
        }

        X11Automation lease;
        try {
            lease = display.beginAutomation(input.token);
        } catch (IllegalStateException error) {
            throw new IdeGuiToolError("input_busy", error.getMessage(), "等待输入结束后重新截图");
        }
        invalidate();
        busy = true;
        return IdeGuiInput.run(main, command, lease, () -> true, cancelled)
            .thenCompose(action -> {
                try {
                    action.put("target_id", targetId).put("input_frame_id", input.id);
                    if (input.token.compositor && action.has("mapped_coordinates"))
                        action.put("input_coordinate_space", "compositor_output_pixels");
                    int edge = Math.max(256, Math.max(input.width, input.height));
                    return IdeGuiObservation.after(main, action, input.digest,
                        () -> capture(display, targetId, edge, cancelled), cancelled, "ui_screenshot", "ui_logs");
                } catch (Exception error) {
                    throw new CompletionException(error);
                }
            })
            .whenCompleteAsync((value, error) -> {
                busy = false;
                if (error != null || value.has("screenshot_error")) invalidate();
            }, main::post);
    }

    private CompletableFuture<JSONObject> capture(X11SessionView display, String targetId, int edge,
            BooleanSupplier cancelled) {
        display.enableAutomation();
        return display.captureRootFrame(edge, allowCompositor, cancelled)
            .thenCompose(capture -> encode(capture.bitmap).thenApplyAsync(image -> {
                try {
                    if (cancelled.getAsBoolean() || !capture.frame.current())
                        throw new IdeGuiToolError("stale_frame", "截图期间目标、几何或输入已变化", SCREENSHOT_RECOVERY);
                    image.put("target_id", targetId);
                    String id = IdeGuiFrame.identify(image, capture.frame);
                    latest = new Frame(display, capture.frame, id, image.getString("pixel_digest"),
                        image.getInt("width"), image.getInt("height"));
                    return image;
                } catch (Exception error) {
                    throw new CompletionException(error);
                }
            }, main::post));
    }

    private CompletableFuture<JSONObject> captureViewport(X11SessionView display, String targetId,
            BooleanSupplier cancelled, Throwable rootError) {
        if (cancelled.getAsBoolean()) throw new CompletionException(rootError);
        // Preserve read-only screenshots for outputs without a validated input geometry.
        return display.captureFrame(CAPTURE_EDGE).thenCompose(UiAgentGui::encode).thenApplyAsync(image -> {
            if (cancelled.getAsBoolean()) throw new CompletionException(rootError);
            try {
                image.remove("coordinate_space");
                return image.put("target_id", targetId).put("scope", "x11_presented_viewport")
                    .put("input_unavailable", "完整输出画面不可用，当前截图仅供观察");
            } catch (Exception error) {
                throw new CompletionException(error);
            }
        }, main::post);
    }

    private static CompletableFuture<JSONObject> encode(Bitmap bitmap) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return IdeGuiFrame.encode(bitmap);
            } catch (Exception error) {
                throw new CompletionException(error);
            }
        });
    }

    private static final class Frame {
        final X11SessionView display;
        final X11SessionView.AutomationFrame token;
        final String id, digest;
        final int width, height;

        Frame(X11SessionView display, X11SessionView.AutomationFrame token, String id, String digest,
                int width, int height) {
            this.display = display;
            this.token = token;
            this.id = id;
            this.digest = digest;
            this.width = width;
            this.height = height;
        }
    }
}
