/*
 * Copyright (C) 2026 The MegaMek Team. All Rights Reserved.
 *
 * This file is part of MegaMek.
 *
 * MegaMek is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License (GPL),
 * version 3 or (at your option) any later version.
 *
 * MegaMek is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty
 * of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.
 *
 * A copy of the GPL should have been included with this project;
 * if not, see <https://www.gnu.org/licenses/>.
 */

package megamek.client.ui.clientGUI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;

import org.junit.jupiter.api.Test;

class DiceRevealSoundResourceTest {

    @Test
    void diceRollSoundIsPackagedAsShortPcmAudio() throws Exception {
        byte[] soundBytes;
        try (InputStream stream = DiceRevealDialog.class.getResourceAsStream(
              "/megamek/client/sounds/dice/dice-roll.wav")) {
            assertNotNull(stream);
            soundBytes = stream.readAllBytes();
        }

        try (var audioStream = AudioSystem.getAudioInputStream(new ByteArrayInputStream(soundBytes))) {
            AudioFormat format = audioStream.getFormat();
            assertEquals(AudioFormat.Encoding.PCM_SIGNED, format.getEncoding());
            assertEquals(16, format.getSampleSizeInBits());
            assertEquals(44_100, format.getSampleRate());
            assertTrue(format.getChannels() == 1 || format.getChannels() == 2);
            assertFalse(format.isBigEndian());
            double durationSeconds = audioStream.getFrameLength() / format.getFrameRate();
            assertTrue(durationSeconds >= 0.35 && durationSeconds <= 0.45,
                  "Expected a 350-450 ms sound, got " + durationSeconds + " seconds");
            byte[] pcmBytes = audioStream.readAllBytes();
            int peak = 0;
            for (int i = 0; i + 1 < pcmBytes.length; i += 2) {
                short sample = (short) ((pcmBytes[i + 1] << 8) | (pcmBytes[i] & 0xFF));
                peak = Math.max(peak, Math.abs((int) sample));
            }
            assertTrue(peak >= 0.8 * Short.MAX_VALUE, "Expected normalized audio, got peak " + peak);
        }
    }
}
