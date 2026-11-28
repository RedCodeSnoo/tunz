package app.tunz.di

import android.content.Context
import androidx.room.Room
import app.tunz.data.db.DownloadDao
import app.tunz.data.db.SearchHistoryDao
import app.tunz.data.db.TrackDao
import app.tunz.data.db.TunzDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): TunzDatabase =
        Room.databaseBuilder(context, TunzDatabase::class.java, "tunz.db").build()

    @Provides
    fun provideTrackDao(db: TunzDatabase): TrackDao = db.trackDao()

    @Provides
    fun provideSearchHistoryDao(db: TunzDatabase): SearchHistoryDao = db.searchHistoryDao()

    @Provides
    fun provideDownloadDao(db: TunzDatabase): DownloadDao = db.downloadDao()

    @Provides
    @Singleton
    fun provideOkHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
}
