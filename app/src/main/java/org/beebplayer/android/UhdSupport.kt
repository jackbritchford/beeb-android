// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.view.Display

/** Capability gate, not a claim that the TV is currently outputting HDR. */
data class UhdSupport(val supported: Boolean, val description: String) {
    companion object {
        fun inspect(context: Context): UhdSupport = runCatching {
            val display=context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            val hlg=display?.hdrCapabilities?.supportedHdrTypes?.contains(Display.HdrCapabilities.HDR_TYPE_HLG)==true
            val main10=MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.any { codec ->
                !codec.isEncoder && codec.supportedTypes.any { it.equals("video/hevc",true) } && runCatching {
                    val c=codec.getCapabilitiesForType("video/hevc")
                    c.profileLevels.any { it.profile==MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 || it.profile==MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 } && c.videoCapabilities?.isSizeSupported(3840,2160)==true
                }.getOrDefault(false)
            }
            when {
                !hlg -> UhdSupport(false, context.getString(R.string.no_hlg))
                !main10 -> UhdSupport(false, context.getString(R.string.no_decoder))
                else -> UhdSupport(true, context.getString(R.string.supports_uhd))
            }
        }.getOrElse { UhdSupport(false, context.getString(R.string.unknown_support)) }
    }
}
