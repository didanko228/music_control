package com.github.charlyb01.music_control.mixin;

import com.github.charlyb01.music_control.client.SoundEventRegistry;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.sound.MusicSound;
import net.minecraft.sound.MusicType;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MinecraftClient.class)
public class MinecraftClientMixin {

    @Shadow @Nullable public ClientPlayerEntity player;

    @ModifyExpressionValue(
            method = "getMusicInstance",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/Optional;orElse(Ljava/lang/Object;)Ljava/lang/Object;"
            )
    )
    private Object modifyMusic(Object original) {
        if (!(original instanceof MusicSound musicSound)) {
            return original;
        }

        return getMusicFromMap(musicSound);
    }

    @Unique
    private MusicSound getMusicFromMap(MusicSound original) {
        if (this.player == null) return original;

        var world = this.player.getEntityWorld();
        var registryEntry = world.getBiome(this.player.getBlockPos());
        var registryKey = registryEntry.getKey().orElse(null);

        if (registryKey == null || !SoundEventRegistry.BIOME_MUSIC_MAP.containsKey(registryKey)) {
            return original;
        }

        return MusicType.createIngameMusic(
                RegistryEntry.of(SoundEventRegistry.BIOME_MUSIC_MAP.get(registryKey))
        );
    }
}