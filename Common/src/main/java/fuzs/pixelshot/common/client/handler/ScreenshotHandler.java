package fuzs.pixelshot.common.client.handler;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.Window;
import fuzs.pixelshot.common.Pixelshot;
import fuzs.pixelshot.common.config.ClientConfig;
import fuzs.puzzleslib.common.api.client.core.v1.context.KeyMappingsContext;
import fuzs.puzzleslib.common.api.client.key.v1.KeyActivationContext;
import fuzs.puzzleslib.common.api.client.key.v1.KeyMappingHelper;
import fuzs.puzzleslib.common.api.event.v1.core.EventResult;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Util;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.function.Consumer;

public class ScreenshotHandler {
    public static final ScreenshotHandler INSTANCE = new ScreenshotHandler();
    public static final MutableComponent COMPONENT_SCREENSHOT_TAKE = Component.translatable("screenshot.take");
    public static final KeyMapping KEY_HIGH_RESOLUTION_SCREENSHOT = KeyMappingHelper.registerKeyMapping(Pixelshot.id(
            "high_resolution_screenshot"), InputConstants.KEY_F9);
    public static final KeyMapping KEY_PANORAMIC_SCREENSHOT = KeyMappingHelper.registerUnboundKeyMapping(Pixelshot.id(
            "panoramic_screenshot"));

    private ClientConfig.@Nullable HighResolutionMode mode;
    private float zoom = 1.0F;
    private float zoomX;
    private float zoomY;
    @Nullable
    private TiledScreenshot tiledScreenshot;

    public static void onRegisterKeyMappings(KeyMappingsContext context) {
        context.registerKeyMapping(KEY_HIGH_RESOLUTION_SCREENSHOT, KeyActivationContext.GAME);
        context.registerKeyMapping(KEY_PANORAMIC_SCREENSHOT, KeyActivationContext.GAME);
    }

    /**
     * @see Screenshot#getFile(File)
     */
    public static File getFile(File gameDirectory, String fileNamePrefix, String fileExtension) {
        String fileName = fileNamePrefix + Util.getFilenameFormattedDateTime();
        int fileCount = 1;
        while (true) {
            File file = new File(gameDirectory, fileName + (fileCount == 1 ? "" : "_" + fileCount) + fileExtension);
            if (!file.exists()) {
                return file;
            }

            ++fileCount;
        }
    }

    public boolean isHugeScreenshotMode() {
        return this.mode != null;
    }

    public void applyProjectionMatrix(Matrix4f projectionMatrix) {
        if (this.mode != ClientConfig.HighResolutionMode.ZOOM || this.zoom == 1.0F) {
            return;
        }

        Matrix4f transform = new Matrix4f().translate(this.zoomX, -this.zoomY, 0.0F).scale(this.zoom, this.zoom, 1.0F);
        projectionMatrix.set(transform.mul(projectionMatrix));
    }

    public EventResult onKeyPress(KeyEvent keyEvent, int action) {
        Minecraft minecraft = Minecraft.getInstance();
        // Don't allow this when any screen is open, as it does not render the screen layer anyway.
        // Also means we do not have to deal with the keybindings screen when checking key mapping matches.
        if (action == InputConstants.PRESS && minecraft.screen == null) {
            if (KeyMappingHelper.isKeyActiveAndMatches(KEY_HIGH_RESOLUTION_SCREENSHOT, keyEvent)) {
                if (this.mode == null && this.tiledScreenshot == null) {
                    int originalWidth = minecraft.getWindow().getWidth();
                    int originalHeight = minecraft.getWindow().getHeight();
                    int imageWidth = Pixelshot.CONFIG.get(ClientConfig.class).highResolutionScreenshots.imageWidth;
                    int imageHeight = Pixelshot.CONFIG.get(ClientConfig.class).highResolutionScreenshots.imageHeight;
                    Consumer<Component> callback = (Component component) -> minecraft.execute(() -> {
                        minecraft.gui.getChat().addClientSystemMessage(component);
                    });
                    callback.accept(COMPONENT_SCREENSHOT_TAKE);
                    ClientConfig.HighResolutionMode mode = Pixelshot.CONFIG.get(ClientConfig.class).highResolutionScreenshots.screenshotMode;
                    this.setHugeScreenshotMode(mode);
                    try {
                        switch (mode) {
                            case RESIZE -> this.grabHugeScreenshot(minecraft,
                                    originalWidth,
                                    originalHeight,
                                    imageWidth,
                                    imageHeight,
                                    callback);
                            case ZOOM -> this.grabTiledScreenshot(minecraft,
                                    originalWidth,
                                    originalHeight,
                                    imageWidth,
                                    imageHeight,
                                    callback);
                        }
                    } finally {
                        this.setHugeScreenshotMode(null);
                        this.zoom = 1.0F;
                    }
                }
            }

            if (KeyMappingHelper.isKeyActiveAndMatches(KEY_PANORAMIC_SCREENSHOT, keyEvent)
                    && !OrthoViewHandler.INSTANCE.isActive()) {
                Component component = minecraft.grabPanoramixScreenshot(minecraft.gameDirectory);
                minecraft.execute(() -> {
                    minecraft.gui.getChat().addClientSystemMessage(component);
                });
            }
        }

        return EventResult.PASS;
    }

    private void setHugeScreenshotMode(ClientConfig.@Nullable HighResolutionMode mode) {
        this.mode = mode;
        Minecraft.getInstance().gameRenderer.setRenderBlockOutline(mode == null);
    }

    /**
     * Loosely based on {@link Minecraft#grabPanoramixScreenshot(File)} to allow for changing game resolution before
     * rendering the screenshot.
     * <p>
     * Limited by the current system maximum window size, in that case tiled rendering works better.
     */
    private void grabHugeScreenshot(Minecraft minecraft, int originalWidth, int originalHeight, int imageWidth, int imageHeight, Consumer<Component> callback) {
        Window window = minecraft.getWindow();
        GameRenderer gameRenderer = minecraft.gameRenderer;
        RenderTarget target = minecraft.getMainRenderTarget();
        try {
            window.setWidth(imageWidth);
            window.setHeight(imageHeight);
            target.resize(imageWidth, imageHeight);
            gameRenderer.update(DeltaTracker.ONE, true);
            gameRenderer.extract(DeltaTracker.ONE, true);
            gameRenderer.renderLevel(DeltaTracker.ONE);
            String fileName = getFile(minecraft.gameDirectory, "huge_", ".png").getName();
            Screenshot.grab(minecraft.gameDirectory, fileName, target, 1, callback);
        } finally {
            window.setWidth(originalWidth);
            window.setHeight(originalHeight);
            target.resize(originalWidth, originalHeight);
        }
    }

    /**
     * Keeps the framebuffer at its current size and renders the screenshot as zoomed tiles.
     * <p>
     * Unlike {@link #grabHugeScreenshot}, this is not limited by the maximum supported render target size.
     */
    private void grabTiledScreenshot(Minecraft minecraft, int tileWidth, int tileHeight, int imageWidth, int imageHeight, Consumer<Component> callback) {
        GameRenderer gameRenderer = minecraft.gameRenderer;
        RenderTarget target = minecraft.getMainRenderTarget();
        if (target.width != tileWidth || target.height != tileHeight) {
            gameRenderer.resize(tileWidth, tileHeight);
        }

        File picDir = new File(minecraft.gameDirectory, Screenshot.SCREENSHOT_DIR);
        picDir.mkdir();
        File file = getFile(picDir, "huge_", ".png");
        NativeImage image;
        try {
            image = new NativeImage(imageWidth, imageHeight, false);
        } catch (Throwable throwable) {
            Pixelshot.LOGGER.warn("Couldn't create screenshot", throwable);
            callback.accept(Component.translatable("screenshot.failure", throwable.getMessage()));
            return;
        }

        TiledScreenshot capture = new TiledScreenshot(image, file, callback);
        this.tiledScreenshot = capture;
        try {
            float zoom = Math.max((float) imageWidth / (float) tileWidth, (float) imageHeight / (float) tileHeight);
            for (int y = 0; y < imageHeight; y += tileHeight) {
                for (int x = 0; x < imageWidth; x += tileWidth) {
                    float zoomX = ((float) (imageWidth - tileWidth) - (float) (x * 2)) / (float) tileWidth;
                    float zoomY = ((float) (imageHeight - tileHeight) - (float) (y * 2)) / (float) tileHeight;
                    this.renderZoomed(gameRenderer, zoom, zoomX, zoomY);
                    int tileX = x;
                    int tileY = y;
                    int copyWidth = Math.min(tileWidth, imageWidth - tileX);
                    int copyHeight = Math.min(tileHeight, imageHeight - tileY);
                    Screenshot.takeScreenshot(target, (NativeImage tile) -> {
                        capture.addTile(tile, tileX, tileY, copyWidth, copyHeight);
                    });
                    capture.pendingTiles++;
                }
            }
        } catch (Throwable throwable) {
            capture.fail(throwable);
            return;
        }

        capture.finishIssuing();
    }

    private void renderZoomed(GameRenderer gameRenderer, float zoom, float zoomX, float zoomY) {
        this.zoom = zoom;
        this.zoomX = zoomX;
        this.zoomY = zoomY;
        try {
            gameRenderer.update(DeltaTracker.ONE, true);
            gameRenderer.extract(DeltaTracker.ONE, true);
            gameRenderer.renderLevel(DeltaTracker.ONE);
        } finally {
            this.zoom = 1.0F;
            this.zoomX = 0.0F;
            this.zoomY = 0.0F;
        }
    }

    private class TiledScreenshot {
        private final NativeImage image;
        private final File file;
        private final Consumer<Component> callback;
        private int pendingTiles;
        private int receivedTiles;
        private boolean issuing = true;
        @Nullable
        private Throwable failure;

        private TiledScreenshot(NativeImage image, File file, Consumer<Component> callback) {
            this.image = image;
            this.file = file;
            this.callback = callback;
        }

        private void addTile(NativeImage tile, int tileX, int tileY, int copyWidth, int copyHeight) {
            try (tile) {
                if (this.failure == null) {
                    tile.copyRect(this.image, 0, 0, tileX, tileY, copyWidth, copyHeight, false, false);
                }
            } catch (Throwable throwable) {
                this.failure = throwable;
            }

            this.receivedTiles++;
            this.tryFinish();
        }

        private void finishIssuing() {
            this.issuing = false;
            this.tryFinish();
        }

        private void fail(Throwable throwable) {
            this.failure = throwable;
            this.issuing = false;
            this.tryFinish();
        }

        private void tryFinish() {
            if (this.issuing || this.receivedTiles != this.pendingTiles) {
                return;
            }

            if (ScreenshotHandler.this.tiledScreenshot == this) {
                ScreenshotHandler.this.tiledScreenshot = null;
            }

            Throwable throwable = this.failure;
            if (throwable != null) {
                this.image.close();
                Pixelshot.LOGGER.warn("Couldn't save screenshot", throwable);
                this.callback.accept(Component.translatable("screenshot.failure", throwable.getMessage()));
                return;
            }

            Util.ioPool().execute(() -> {
                try (NativeImage image = this.image) {
                    image.writeToFile(this.file);
                    MutableComponent component = Component.literal(this.file.getName())
                            .withStyle(ChatFormatting.UNDERLINE)
                            .withStyle(s -> s.withClickEvent(new ClickEvent.OpenFile(this.file.getAbsoluteFile())));
                    this.callback.accept(Component.translatable("screenshot.success", component));
                } catch (Exception exception) {
                    Pixelshot.LOGGER.warn("Couldn't save screenshot", exception);
                    this.callback.accept(Component.translatable("screenshot.failure", exception.getMessage()));
                }
            });
        }
    }
}
