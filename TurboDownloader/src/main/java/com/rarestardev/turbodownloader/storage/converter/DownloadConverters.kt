package com.rarestardev.turbodownloader.storage.converter

import androidx.room.TypeConverter
import com.rarestardev.turbodownloader.state.DownloadStatus
import com.rarestardev.turbodownloader.state.PauseReason

/** Room type converters that store [DownloadStatus] and [PauseReason] by name. */
class DownloadConverters {

    /** Stores [value] as its enum name. */
    @TypeConverter
    fun fromDownloadStatus(value: DownloadStatus?): String? =
        value?.name

    /** Reads a status stored by [fromDownloadStatus]. */
    @TypeConverter
    fun toDownloadStatus(value: String?): DownloadStatus? =
        value?.let { DownloadStatus.valueOf(it) }

    /** Stores [value] as its enum name. */
    @TypeConverter
    fun fromPauseReason(value: PauseReason?): String? =
        value?.name

    /** Reads a pause reason stored by [fromPauseReason]. */
    @TypeConverter
    fun toPauseReason(value: String?): PauseReason? =
        value?.let { PauseReason.valueOf(it) }
}