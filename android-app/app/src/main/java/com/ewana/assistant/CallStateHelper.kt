package com.ewana.assistant

import android.content.Context
import android.media.AudioManager

object CallStateHelper {
    /**
     * Returns true whenever the phone is in a cellular or VoIP call.
     * Ewana uses this to automatically mute TTS voice and switch to silent floating text
     * so the other person on the call never hears her.
     */
    fun isUserInCall(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return am.mode == AudioManager.MODE_IN_CALL ||
               am.mode == AudioManager.MODE_IN_COMMUNICATION ||
               am.mode == AudioManager.MODE_RINGTONE
    }
}
