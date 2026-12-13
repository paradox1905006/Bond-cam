package com.dparadox.bondcam.core.database

import androidx.room.TypeConverter
import com.dparadox.bondcam.core.model.DownloadSource
import com.dparadox.bondcam.core.model.DownloadState
import com.dparadox.bondcam.core.model.JobKind
import com.dparadox.bondcam.core.model.JobState
import com.dparadox.bondcam.core.model.RecordingEngine
import com.dparadox.bondcam.core.model.RtspTransport
import com.dparadox.bondcam.core.model.TopicRole
import com.dparadox.bondcam.core.model.TransferStatus

/** Enums are stored as their names so queries can compare against string literals. */
class Converters {
    @TypeConverter fun fromTransport(v: RtspTransport): String = v.name
    @TypeConverter fun toTransport(v: String): RtspTransport = RtspTransport.valueOf(v)

    @TypeConverter fun fromStatus(v: TransferStatus): String = v.name
    @TypeConverter fun toStatus(v: String): TransferStatus = TransferStatus.valueOf(v)

    @TypeConverter fun fromKind(v: JobKind): String = v.name
    @TypeConverter fun toKind(v: String): JobKind = JobKind.valueOf(v)

    @TypeConverter fun fromJobState(v: JobState): String = v.name
    @TypeConverter fun toJobState(v: String): JobState = JobState.valueOf(v)

    @TypeConverter fun fromRole(v: TopicRole): String = v.name
    @TypeConverter fun toRole(v: String): TopicRole = TopicRole.valueOf(v)

    @TypeConverter fun fromDownloadState(v: DownloadState): String = v.name
    @TypeConverter fun toDownloadState(v: String): DownloadState = DownloadState.valueOf(v)

    @TypeConverter fun fromDownloadSource(v: DownloadSource): String = v.name
    @TypeConverter fun toDownloadSource(v: String): DownloadSource = DownloadSource.valueOf(v)

    @TypeConverter fun fromEngine(v: RecordingEngine): String = v.name
    @TypeConverter fun toEngine(v: String): RecordingEngine = RecordingEngine.valueOf(v)
}
