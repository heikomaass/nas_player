package de.maass.nasmixes.di

import android.content.Context
import androidx.room.Room
import androidx.work.WorkManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import de.maass.nasmixes.data.db.AppDatabase
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "nasmixes.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides fun trackDao(db: AppDatabase) = db.tracks()
    @Provides fun playlistDao(db: AppDatabase) = db.playlists()

    @Provides fun workManager(@ApplicationContext context: Context) = WorkManager.getInstance(context)
}
