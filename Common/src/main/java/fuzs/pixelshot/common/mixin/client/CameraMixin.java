package fuzs.pixelshot.common.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import fuzs.pixelshot.common.client.handler.OrthoViewHandler;
import fuzs.pixelshot.common.client.handler.ScreenshotHandler;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class CameraMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @ModifyExpressionValue(method = "createCullFrustum",
                            at = @At(value = "INVOKE",
                                     target = "Lorg/joml/Matrix4f;perspective(FFFFZ)Lorg/joml/Matrix4f;"))
    private Matrix4f createCullFrustum(Matrix4f projectionMatrix) {
        if (OrthoViewHandler.INSTANCE.isActive()) {
            OrthoViewHandler.INSTANCE.applyProjectionMatrix(projectionMatrix, this.minecraft, 1.0F, true);
        }

        return projectionMatrix;
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    public void extractRenderState(CameraRenderState cameraState, DeltaTracker deltaTracker, CallbackInfo callback) {
        // Without this most render buffers are not properly resized
        // Only change this method, not the corresponding field in this instance as it also controls field of view.
        if (ScreenshotHandler.INSTANCE.isHugeScreenshotMode()) {
            cameraState.isPanoramicMode = true;
        }
    }
}
