package com.github.charlyb01.music_control.mixin;

import com.github.charlyb01.music_control.client.SoundEventRegistry;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.sounds.Music;
import net.minecraft.sounds.Musics;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Minecraft.class)
public class MinecraftClientMixin {

    @Shadow @Nullable public LocalPlayer player;

    @ModifyExpressionValue(
            method = "getSituationalMusic",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/Optional;orElse(Ljava/lang/Object;)Ljava/lang/Object;"
            )
    )
    private Object modifyMusic(Object original) {
        if (!(original instanceof Music musicSound)) {
            return original;
        }

        return getMusicFromMap(musicSound);
    }

    @Unique
    private Music getMusicFromMap(Music original) {
        if (this.player == null) return original;

        var world = this.player.level();
        var registryEntry = world.getBiome(this.player.blockPosition());
        var registryKey = registryEntry.unwrapKey().orElse(null);

        if (registryKey == null || !SoundEventRegistry.BIOME_MUSIC_MAP.containsKey(registryKey)) {
            return original;
        }

        return Musics.createGameMusic(
                Holder.direct(SoundEventRegistry.BIOME_MUSIC_MAP.get(registryKey))
        );
    }
}