package com.dparadox.bondcam.core.model

/** Upload and backup pipeline states (spec section 15). */
enum class TransferStatus {
    RECORDING, FINALIZING, REMUXING, RECORDING_DONE, PARTIAL_RECOVERED, VALIDATING, QUEUED,
    WAITING_FOR_NETWORK, UPLOADING, PRIMARY_DONE, BACKUP_PENDING, BACKUP_IN_PROGRESS,
    BACKUP_DONE, RETRY_WAIT, FAILED, CANCELLED, CORRUPTED,
}

enum class JobKind { PRIMARY_UPLOAD, BACKUP_COPY }

enum class JobState { PENDING, RUNNING, WAITING, RETRY_WAIT, PAUSED, DONE, FAILED, CANCELLED }

enum class TopicRole { PRIMARY, BACKUP, DATABASE, STATUS }

enum class DownloadState { QUEUED, DOWNLOADING, DONE, FAILED, CANCELLED }

enum class DownloadSource { PRIMARY, BACKUP }

enum class RecordingEngine { ENGINE_A, ENGINE_B }
