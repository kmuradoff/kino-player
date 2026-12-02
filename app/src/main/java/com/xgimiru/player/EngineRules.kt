package com.xgimiru.player

import androidx.media3.common.PlaybackException

/**
 * Which engine plays a link. Media3 always plays first, libVLC only does what Media3 cannot:
 *  - network folders Media3 has no reader for (NFS, FTP, SFTP),
 *  - an SMB server our SMB reader cannot talk to (SMB1 only, refused login),
 *  - a file whose container or codec Media3 reports as unsupported (old AVI, RMVB, WMV ...).
 * A fallback happens once per file and the player says so in one line. Pure code, host tested.
 *
 * Dolby Vision does not go to libVLC while Media3 can show it: libVLC shows only the HDR10 base layer (profile 5 has
 * none and comes out green), the same thing Media3 shows without the DV decoder. When the DV decoder (or the DV route
 * of the picture) fails, the file plays again on Media3 without it ([Why.DV_BASE]: profiles 7 and 8 as HDR10, profile
 * 5 through our own render). Only when that try fails too does the picture go to libVLC, as any format Media3 cannot
 * decode.
 */
object EngineRules {
    enum class Kind { MEDIA3, VLC }

    /** Why libVLC plays: [NONE] for Media3. Each reason has its own one-line notice. */
    enum class Why { NONE, SHARE, FORMAT, SMB_READ, DV_BASE }

    data class Plan(val kind: Kind, val why: Why)

    /**
     * What went wrong in Media3, as far as the engine choice cares. [DV_PICTURE]: the picture of a Dolby Vision file
     * failed in a way that is a format problem (decoder, container, no decoder for the track).
     */
    enum class Problem { FORMAT, READ, OTHER, DV_PICTURE }

    /** Network folders that only libVLC can read. SMB goes through Media3 ([com.xgimiru.player.net.SmbDataSource]). */
    val VLC_ONLY = setOf("nfs", "ftp", "ftps", "sftp")

    private val FORMAT_CODES = setOf(
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    )

    private val READ_CODES = setOf(
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
    )

    fun first(scheme: String?): Plan =
        if (scheme?.lowercase() in VLC_ONLY) Plan(Kind.VLC, Why.SHARE) else Plan(Kind.MEDIA3, Why.NONE)

    /**
     * [dvPicture]: the file's picture is Dolby Vision and the failing part is not the sound (the renderer's format is a
     * video one, or Media3 does not say which part failed).
     */
    fun problem(errorCode: Int, dvPicture: Boolean = false): Problem = when (errorCode) {
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED -> Problem.FORMAT
        in FORMAT_CODES -> if (dvPicture) Problem.DV_PICTURE else Problem.FORMAT
        in READ_CODES -> Problem.READ
        else -> Problem.OTHER
    }

    /** The failing part of a Dolby Vision file is its picture: [failingMime] is the renderer's format, null unknown. */
    fun dvPicture(dvFile: Boolean, failingMime: String?): Boolean =
        dvFile && (failingMime == null || failingMime.startsWith("video/"))

    /**
     * Media3 failed on a file with [scheme]. Returns the plan for one more try, or null: show the error.
     * Network and DRM errors never switch engines (libVLC would fail the same way and hide the cause).
     * A Dolby Vision picture gets one more Media3 try without the DV decoder first ([Why.DV_BASE], [currentWhy] says
     * whether this was it already); libVLC only after that try failed too.
     */
    fun afterError(scheme: String?, problem: Problem, current: Kind, alreadyFellBack: Boolean,
                   currentWhy: Why = Why.NONE): Plan? = when {
        current != Kind.MEDIA3 -> null
        problem == Problem.DV_PICTURE && currentWhy != Why.DV_BASE -> Plan(Kind.MEDIA3, Why.DV_BASE)
        alreadyFellBack -> null
        problem == Problem.FORMAT || problem == Problem.DV_PICTURE -> Plan(Kind.VLC, Why.FORMAT)
        problem == Problem.READ && scheme?.lowercase() == "smb" -> Plan(Kind.VLC, Why.SMB_READ)
        else -> null
    }

    /**
     * Media3 opened the file but has no decoder for its picture or for any of its sound tracks: it would
     * play a black screen or silence instead of failing, so this counts as an unsupported format.
     */
    fun tracksUnsupported(hasVideo: Boolean, videoOk: Boolean, hasAudio: Boolean, audioOk: Boolean) =
        (hasVideo && !videoOk) || (hasAudio && !audioOk)
}
