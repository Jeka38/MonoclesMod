package eu.siacs.conversations.xmpp.jingle;

import android.util.Log;

import java.io.File;

import eu.siacs.conversations.Config;

/**
 * Debug logging for Muji/Jingle signalling.
 *
 * File logging to {@code files/muji.log} is disabled: it grew unbounded, was never rotated and kept
 * sensitive stanzas on disk. Messages now only go to logcat, and the {@code File} parameter is kept
 * so existing call sites do not need to change.
 */
public final class MujiLog {

    private MujiLog() {}

    public static void log(final File filesDir, final String message) {
        Log.d(Config.LOGTAG, "[MUJI] " + message);
    }
}
