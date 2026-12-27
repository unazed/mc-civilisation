package dev.concord.visuals;

import net.minecraft.sounds.Music;
import net.neoforged.neoforge.client.event.SelectMusicEvent;

/** Music in a world comes round sooner than vanilla's 10 to 20 minutes after the last (VisualsConfig: musicGapLeast, musicGapMost). */
final class MusicGaps {
    private static final int MINUTE = 20 * 60;

    private MusicGaps() {
    }

    static void select(SelectMusicEvent event) {
        Music music = event.getMusic();
        int most = VisualsConfig.MUSIC_MOST.get() * MINUTE, least = Math.min(VisualsConfig.MUSIC_LEAST.get() * MINUTE, most);
        // Only music that waits minutes: the menu's, the dragon's and the credits' come one after another as they are.
        if (most == 0 || music == null || music.getMaxDelay() < 5 * MINUTE) return;
        event.setMusic(new Music(music.getEvent(), least, most, music.replaceCurrentMusic()));
    }
}
