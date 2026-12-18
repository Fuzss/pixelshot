package fuzs.pixelshot.common.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import fuzs.pixelshot.common.client.handler.OrthoOverlayHandler;
import fuzs.pixelshot.common.client.handler.OrthoViewHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Hud.class)
abstract class HudMixin {
    @Shadow
    @Final
    private Minecraft minecraft;
    @Shadow
    private boolean isHidden;

    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    public void extractRenderState$extractOverlay(GuiGraphicsExtractor graphics, CallbackInfo callback) {
        if (!OrthoViewHandler.INSTANCE.isActive()) {
            return;
        }

        if (this.isHidden) {
            return;
        }

        this.minecraft.gameRenderer.gameRenderState().guiRenderState.isHudHidden = true;
        OrthoOverlayHandler.INSTANCE.extractOverlay(graphics);
        callback.cancel();
    }

    @ModifyReturnValue(method = "isHidden", at = @At("RETURN"))
    public boolean isHidden$includeHudHidden(boolean original) {
        return original || OrthoViewHandler.INSTANCE.isActive();
    }
}
