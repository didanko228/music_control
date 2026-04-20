package com.github.charlyb01.music_control.mixin;

import com.github.charlyb01.music_control.Utils;
import com.github.charlyb01.music_control.categories.Music;
import com.github.charlyb01.music_control.categories.MusicCategories;
import com.github.charlyb01.music_control.categories.MusicIdentifier;
import com.github.charlyb01.music_control.client.MusicControlClient;
import com.github.charlyb01.music_control.config.ModConfig;
import com.github.charlyb01.music_control.imixin.PauseResumeIMixin;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.MusicManager;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashSet;

import static com.github.charlyb01.music_control.categories.Music.EMPTY_MUSIC;

@Mixin(MusicManager.class)
public abstract class MusicTrackerMixin {
    @Shadow
    @Final
    private Minecraft minecraft;
    @Shadow
    @Final
    private RandomSource random;
    @Shadow
    private int nextSongDelay;
    @Shadow
    private SoundInstance currentMusic;
    @Shadow
    private float currentGain;

    @Shadow public abstract void startPlaying(net.minecraft.sounds.Music music);

    @Unique
    private boolean displayPrompted = false;

    @Inject(method = "startPlaying", at = @At("HEAD"), cancellable = true)
    private void playMusic(net.minecraft.sounds.Music instance, CallbackInfo ci) {

        MusicControlClient.currentEvent = instance != null && instance.sound() != null
                ? instance.sound().value().location()
                : null;

        MusicControlClient.inCustomTracking = false;

        // do nothing if world is not loaded or controller is not enabled
        if (!MusicControlClient.init || this.minecraft.level == null) {
            return;
        }

        // reset the pending time if it should not play
        if (!MusicControlClient.shouldPlay) {
            MusicControlClient.shouldPlay = true;
            this.nextSongDelay = Integer.MAX_VALUE;
            ci.cancel();
            return;
        }

        // stop current music
        boolean wasPlaying = this.minecraft.getSoundManager().isActive(this.currentMusic);
        this.minecraft.getSoundManager().stop(this.currentMusic);

        if (instance != null && this.minecraft.getMusicVolume() <= 0.f) {
            Utils.print(this.minecraft, Component.translatable("music.silent_biome"));
            ci.cancel();
            return;
        }

        if (MusicControlClient.musicSelected != null) {
            // a new music is selected from the menu
            MusicControlClient.currentMusic = MusicControlClient.musicSelected;
            MusicControlClient.musicSelected = null;
        } else if (MusicControlClient.previousMusic) {
            // previous music is assigned
            MusicControlClient.previousMusic = false;
            if (wasPlaying) {
                MusicCategories.PLAYED_MUSICS.pollLast();
            }
            Identifier music = MusicCategories.PLAYED_MUSICS.peekLast();
            if (music != null) {
                MusicControlClient.currentMusic = music;
            }
        } else if (MusicControlClient.loopMusic) {
            // loop mode is on
            // do nothing, use the same music
        } else if (MusicControlClient.currentEvent != null
                && MusicControlClient.currentCategory.equals(Music.DEFAULT_MUSICS)
                && Music.MUSIC_BY_EVENT.containsKey(MusicControlClient.currentEvent)) {
            // normal procedure
            boolean creative = this.minecraft.player != null && this.minecraft.player.isCreative();
            final HashSet<Music> musics = MusicIdentifier.getListFromEvent(
                    MusicControlClient.currentEvent, this.minecraft.player, this.minecraft.level, this.random);

            if (musics.isEmpty()) {
                // this means the current event corresponds to
                // an event with no music.
                MusicControlClient.currentMusic = MusicIdentifier.getFallback(
                        this.minecraft.level.dimension(), creative, this.random);
            } else {
                // play a music from current event
                MusicControlClient.currentMusic = MusicIdentifier.getFromList(musics, this.random);
            }
        } else {
            // just randomly pick one
            // from current category
            MusicControlClient.currentMusic = MusicIdentifier.getFromCategory(this.random);
        }

        if (MusicControlClient.currentMusic != null || (instance != null && instance.sound() != null)) {
            // music in no event and no/default namespace
            // should try play with default player
            this.currentMusic = SimpleSoundInstance.forMusic(MusicControlClient.currentMusic == null
                    ? instance.sound().value()
                    : SoundEvent.createVariableRangeEvent(MusicControlClient.currentMusic));
        }

        if (this.currentMusic.getSound() != SoundManager.EMPTY_SOUND) {
            this.minecraft.getSoundManager().play(this.currentMusic);
            MusicControlClient.inCustomTracking = true;
        }

        displayMusic();

        this.nextSongDelay = Integer.MAX_VALUE;
        ci.cancel();
    }

    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;getSituationalMusic()Lnet/minecraft/sounds/Music;"), cancellable = true)
    private void handleMusic(CallbackInfo ci) {
        handlePreviousMusicKey();
        handleNextMusicKey();
        handleResumePauseKey();
        handleChangeCategoryKey();
        handleDisplayMusicKey();

        if (MusicControlClient.inCustomTracking) {
            if (this.minecraft == null // no client
                    || !MusicControlClient.init || this.minecraft.level == null // not in game
                    || this.currentMusic == null || !this.minecraft.getSoundManager().isActive(this.currentMusic)) { // current stopped
                MusicControlClient.inCustomTracking = false;
            } else {
                // The music in playing could be forcedly replaced by the original tracker
                // if `this.client.getMusicType().shouldReplaceCurrentMusic()` is true.
                // This causes the absence of custom music in some cases (like in the end).
                ci.cancel();
            }
        }

        // Stop decrementing if music paused
        if (MusicControlClient.isPaused &&
                (this.currentMusic == null
                || (this.minecraft != null && !this.minecraft.getSoundManager().isActive(this.currentMusic)))) {
            this.nextSongDelay++;
        }
    }

    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/MusicManager;startPlaying(Lnet/minecraft/sounds/Music;)V"))
    private boolean cancelPlayIfZeroedVolume(MusicManager instance, net.minecraft.sounds.Music music) {
        return this.minecraft.getMusicVolume() > 0.f;
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void fadeNextMusic(CallbackInfo ci) {
        if (this.currentMusic == null) return;
        if (ModConfig.get().general.timer.fadeDuration <= 0) return;

        net.minecraft.sounds.Music instance = this.minecraft.getSituationalMusic();
        if (instance.sound() == null) return;

        float delta = 1.f / (ModConfig.get().general.timer.fadeDuration * 20);
        Identifier nextEvent = instance.sound().value().location();

        if (MusicIdentifier.shouldNotChangeMusic(nextEvent)) {
            if (this.currentGain < 1.f) {
                this.currentGain = Math.min(1.f, this.currentGain + delta);
                this.minecraft.getSoundManager().updateCategoryVolume(this.currentMusic.getSource(), this.currentGain);
            }
        } else {
            this.currentGain = Math.max(0.f, this.currentGain - delta);
            this.minecraft.getSoundManager().updateCategoryVolume(this.currentMusic.getSource(), this.currentGain);

            if (this.currentGain == 0.f) {
                this.minecraft.getSoundManager().stop(this.currentMusic);
                if (this.minecraft.getMusicVolume() > 0.f) {
                    this.startPlaying(instance);
                }
            }
        }
    }

    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/MusicManager;fadePlaying(F)Z"))
    private boolean useOnlyOneFadeMethod(MusicManager instance, float volume, Operation<Boolean> original) {
        return ModConfig.get().general.timer.fadeDuration <= 0 && original.call(instance, volume);
    }

    @Unique
    private void displayMusic() {
        if (ModConfig.get().cosmetics.display.atMusicStart || MusicControlClient.categoryChanged) {
            printMusic();
        }

        if (MusicControlClient.categoryChanged) {
            MusicControlClient.categoryChanged = false;
        }
    }

    @Unique
    private void printPaused() {
        Utils.print(this.minecraft, Component.translatable("music.paused"));
    }

    @Unique
    private void printMusic() {
        if (this.minecraft.level == null)
            return;

        final String currentMusic = this.currentMusic == null || this.currentMusic.getSound() == null
                ? EMPTY_MUSIC
                : this.currentMusic.getSound().getLocation().toString();
        if (currentMusic.equals(EMPTY_MUSIC)) {
            if (!this.displayPrompted) {
                return;
            }
            this.displayPrompted = false;

            if (ModConfig.get().cosmetics.display.remainingSeconds) {
                double remaining = this.nextSongDelay / 20.0;
                Utils.print(this.minecraft, Component.translatable("music.no_playing_with_time", String.valueOf(remaining)));
            } else {
                Utils.print(this.minecraft, Component.translatable("music.no_playing"));
            }
        } else {
            Component category = Component.translatableWithFallback("music.category." + MusicControlClient.currentCategory,
                    MusicControlClient.currentCategory.toUpperCase().replace('_', ' '));
            Component music = Component.translatable(currentMusic);
            Component content = MusicControlClient.categoryChanged
                ? Component.translatable("music.format.category", category, music)
                : music;
            Utils.print(this.minecraft, Component.translatable("record.nowPlaying", content));
        }
    }

    // key pressed event handlers

    @Unique
    private void handlePreviousMusicKey() {
        if (MusicControlClient.previousMusic) {
            if (MusicControlClient.isPaused) {
                MusicControlClient.previousMusic = false;
                printPaused();
            } else {
                this.displayPrompted = ModConfig.get().cosmetics.display.atMusicStart;
                this.startPlaying(null);
            }
        }
    }

    @Unique
    private void handleNextMusicKey() {
        if (MusicControlClient.nextMusic) {
            MusicControlClient.nextMusic = false;
            MusicControlClient.loopMusic = false;

            if (MusicControlClient.isPaused) {
                printPaused();
            } else {
                this.displayPrompted = ModConfig.get().cosmetics.display.atMusicStart;
                this.startPlaying(this.minecraft.getSituationalMusic());
            }
        }
    }

    @Unique
    private void handleResumePauseKey() {
        if (MusicControlClient.pauseResume) {
            MusicControlClient.pauseResume = false;

            if (MusicControlClient.isPaused) {
                MusicControlClient.isPaused = false;
                ((PauseResumeIMixin) this.minecraft.getSoundManager()).music_control$resumeMusic();

                if (this.minecraft.player != null) {
                    Utils.print(this.minecraft, Component.translatable("music.play"));
                }
            } else {
                MusicControlClient.isPaused = true;
                ((PauseResumeIMixin) this.minecraft.getSoundManager()).music_control$pauseMusic();

                if (this.minecraft.player != null) {
                    Utils.print(this.minecraft, Component.translatable("music.pause"));
                }
            }
        }
    }

    @Unique
    private void handleChangeCategoryKey() {
        if (MusicControlClient.nextCategory || MusicControlClient.previousCategory) {
            if (MusicControlClient.isPaused) {
                printPaused();
            } else {
                MusicControlClient.categoryChanged = true;
                MusicCategories.changeCategory(MusicControlClient.nextCategory);
                this.startPlaying(this.minecraft.getSituationalMusic());
            }

            if (MusicControlClient.nextCategory) {
                MusicControlClient.nextCategory = false;
            } else {
                MusicControlClient.previousCategory = false;
            }
        }
    }

    @Unique
    private void handleDisplayMusicKey() {
        if (MusicControlClient.printMusic) {
            MusicControlClient.printMusic = false;
            this.displayPrompted = true;

            printMusic();
        }
    }
}
