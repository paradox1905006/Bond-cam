package com.dparadox.bondcam.di

import android.content.Context
import com.dparadox.bondcam.core.common.DefaultDispatcherProvider
import com.dparadox.bondcam.core.common.DispatcherProvider
import com.dparadox.bondcam.core.common.SystemTimeSource
import com.dparadox.bondcam.core.common.TimeSource
import com.dparadox.bondcam.core.database.BondCamDatabase
import com.dparadox.bondcam.core.database.CameraDao
import com.dparadox.bondcam.core.database.DownloadDao
import com.dparadox.bondcam.core.database.EventDao
import com.dparadox.bondcam.core.database.RecordingDao
import com.dparadox.bondcam.core.database.TopicDao
import com.dparadox.bondcam.core.database.TransferDao
import com.dparadox.bondcam.core.database.createBondCamDatabase
import com.dparadox.bondcam.core.datastore.SettingsDataStore
import com.dparadox.bondcam.core.datastore.createSettingsDataStore
import com.dparadox.bondcam.core.model.MediaToolkit
import com.dparadox.bondcam.core.model.TelegramGateway
import com.dparadox.bondcam.core.security.SecretStore
import com.dparadox.bondcam.core.security.createSecretStore
import com.dparadox.bondcam.data.EventRepositoryImpl
import com.dparadox.bondcam.domain.EventRepository
import com.dparadox.bondcam.media.CompositeMediaToolkit
import com.dparadox.bondcam.rtsp.RtspTester
import com.dparadox.bondcam.telegram.BotBackup
import com.dparadox.bondcam.telegram.RateLimitedGateway
import com.dparadox.bondcam.telegram.TdlibGateway
import com.dparadox.bondcam.telegram.UnavailableGateway
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppProvidesModule {

    @Provides @Singleton
    fun provideTimeSource(): TimeSource = SystemTimeSource

    @Provides @Singleton
    fun provideDispatchers(): DispatcherProvider = DefaultDispatcherProvider

    @Provides @Singleton
    fun provideDatabase(@ApplicationContext context: Context): BondCamDatabase = createBondCamDatabase(context)

    @Provides fun provideEventDao(db: BondCamDatabase): EventDao = db.eventDao()
    @Provides fun provideCameraDao(db: BondCamDatabase): CameraDao = db.cameraDao()
    @Provides fun provideRecordingDao(db: BondCamDatabase): RecordingDao = db.recordingDao()
    @Provides fun provideTransferDao(db: BondCamDatabase): TransferDao = db.transferDao()
    @Provides fun provideTopicDao(db: BondCamDatabase): TopicDao = db.topicDao()
    @Provides fun provideDownloadDao(db: BondCamDatabase): DownloadDao = db.downloadDao()

    @Provides @Singleton
    fun provideSettingsDataStore(@ApplicationContext context: Context): SettingsDataStore = createSettingsDataStore(context)

    @Provides @Singleton
    fun provideSecretStore(@ApplicationContext context: Context): SecretStore = createSecretStore(context)

    @Provides @Singleton
    fun provideRtspTester(dispatchers: DispatcherProvider): RtspTester = RtspTester(dispatchers.io)

    @Provides @Singleton
    fun provideBotBackup(secrets: SecretStore, settings: SettingsDataStore): BotBackup = BotBackup(secrets, settings)

    /** TDLib if its library is bundled, otherwise a gateway that reports "not installed". Always rate limited. */
    @Provides @Singleton
    fun provideTelegramGateway(@ApplicationContext context: Context, time: TimeSource): TelegramGateway {
        val raw: TelegramGateway = if (TdlibGateway.isAvailable()) TdlibGateway(context) else UnavailableGateway()
        return RateLimitedGateway(raw, time)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AppBindsModule {
    @Binds @Singleton
    abstract fun bindEventRepository(impl: EventRepositoryImpl): EventRepository

    @Binds @Singleton
    abstract fun bindMediaToolkit(impl: CompositeMediaToolkit): MediaToolkit
}
