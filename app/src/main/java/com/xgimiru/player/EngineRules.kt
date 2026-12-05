package com.xgimiru.player

import androidx.media3.common.PlaybackException
import com.xgimiru.player.dovi.HdrPolicy

/**
 * Which engine plays a link. Media3 always plays first, libVLC only does what Media3 cannot:
 *  - network folders Media3 has no reader for (NFS, FTP, SFTP),
 *  - an SMB server our SMB reader cannot talk to (SMB1 only, refused login),
 *  - a file whose container or codec Media3 reports as unsupported (old AVI, RMVB, WMV ...).
 * A fallback happens once per file and the player says so in one line. Pure code, host tested.
 *
 * Dolby Vision never goes to libVLC because of Dolby Vision. What decides is the decoder that failed ([Dv]):
 *  - the Dolby Vision decoder ([Dv.DECODER]): the file plays again on Media3 without it ([Why.DV_BASE]: profiles 7
 *    and 8 as their HDR10 base layer on the plain HEVC decoder, profile 5 through our own render). If the picture
 *    still needs the DV decoder in that try (a profile the plain decoders do not take), the error is shown;
 *  - profile 5 in our own render ([Dv.PROFILE5]): the error is shown, libVLC would show it green and purple;
 *  - the plain HEVC decoder playing the HDR10 base layer ([Dv.NONE], also the try without the DV decoder): a real
 *    decoder failure that is not about Dolby Vision, so libVLC may take it once, as any format Media3 cannot decode.
 *    libVLC then shows the same HDR10 base layer.
 */
object EngineRules {
    enum class Kind { MEDIA3, VLC }

    /** Why libVLC plays: [NONE] for Media3. Each reason has its own one-line notice. */
    enum class Why { NONE, SHARE, FORMAT, SMB_READ, DV_BASE }

    data class Plan(val kind: Kind, val why: Why)

    /**
     * What went wrong in Media3, as far as the engine choice cares. [DV_PICTURE]: the Dolby Vision decoder failed on
     * the picture (or Media3 has none for the track). [DV_FINAL]: a Dolby Vision picture no other engine shows better
     * (profile 5 in our own render): the error is shown.
     */
    enum class Problem { FORMAT, READ, OTHER, DV_PICTURE, DV_FINAL }

    /** Which decoder shows the picture of the file, as far as Dolby Vision goes. */
    enum class Dv {
        /** Not Dolby Vision, or Dolby Vision as its HDR10 base layer on the plain HEVC decoder. */
        NONE,
        /** The Dolby Vision decoder. */
        DECODER,
        /** Profile 5 through our own render (the plain HEVC decoder plus our colour conversion). */
        PROFILE5,
    }

    /** How the picture of a file with the Dolby Vision [plan] is decoded (null: not Dolby Vision). */
    fun dv(plan: HdrPolicy.Plan?): Dv = when {
        plan == null -> Dv.NONE
        plan.route == HdrPolicy.Route.SOFT5 -> Dv.PROFILE5
        plan.profile > 0 && (plan.route == HdrPolicy.Route.PASS || plan.route == HdrPolicy.Route.DV_EDIT) -> Dv.DECODER
        else -> Dv.NONE   // STRIP: the HDR10 base layer on the plain HEVC decoder; HEVC_EDIT; plain HEVC
    }

    /** The format problems: never a pause in the data (a torrent that has not loaded yet). */
    fun isFormat(problem: Problem) = problem == Problem.FORMAT || problem == Problem.DV_PICTURE || problem == Problem.DV_FINAL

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
     * [dv]: how the failing part was decoded ([failing]: [Dv.NONE] when the failing part is the sound). A format
     * error of the Dolby Vision decoder is [Problem.DV_PICTURE], of profile 5 in our own render [Problem.DV_FINAL].
     */
    fun problem(errorCode: Int, dv: Dv = Dv.NONE): Problem = when (errorCode) {
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED -> Problem.FORMAT
        in FORMAT_CODES -> when (dv) {
            Dv.NONE -> Problem.FORMAT
            Dv.DECODER -> Problem.DV_PICTURE
            Dv.PROFILE5 -> Problem.DV_FINAL
        }
        in READ_CODES -> Problem.READ
        else -> Problem.OTHER
    }

    /**
     * The decoder of the failing part: [picture] for the picture, [Dv.NONE] for the sound. [failingMime] is the
     * failing renderer's format, null when Media3 does not say (then the picture counts).
     */
    fun failing(picture: Dv, failingMime: String?): Dv =
        if (failingMime == null || failingMime.startsWith("video/")) picture else Dv.NONE

    /**
     * Media3 failed on a file with [scheme]. Returns the plan for one more try, or null: show the error.
     * Network and DRM errors never switch engines (libVLC would fail the same way and hide the cause).
     * A failing Dolby Vision decoder gets one more Media3 try without it ([Why.DV_BASE]; [currentWhy] says whether
     * this was it already), never libVLC; [Problem.DV_FINAL] shows the error.
     */
    fun afterError(scheme: String?, problem: Problem, current: Kind, alreadyFellBack: Boolean,
                   currentWhy: Why = Why.NONE): Plan? = when {
        current != Kind.MEDIA3 -> null
        problem == Problem.DV_PICTURE -> if (currentWhy != Why.DV_BASE) Plan(Kind.MEDIA3, Why.DV_BASE) else null
        problem == Problem.DV_FINAL -> null
        alreadyFellBack -> null
        problem == Problem.FORMAT -> Plan(Kind.VLC, Why.FORMAT)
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
