package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        Channel::class,
        EpgProgram::class,
        StreamHealthEntity::class,
        SourceCacheEntity::class,
        SourceRegistryEntity::class,
        StreamCandidateEntity::class,
        PlaybackSessionEntity::class,
        PlaybackErrorEntity::class,
        ChannelAliasEntity::class,
        ChannelCategoryEntity::class,
        FavoriteEntity::class,
        WatchHistoryEntity::class,
        DeviceProfileEntity::class,
        VerifiedLogoEntity::class,
        ChannelSourceEntity::class,
        StreamPlaybackTestEntity::class,
        SourceSyncHistoryEntity::class,
        RegionalAvailabilityEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun channelDao(): ChannelDao
    abstract fun epgDao(): EpgDao
    abstract fun streamHealthDao(): StreamHealthDao
    abstract fun sourceCacheDao(): SourceCacheDao
    abstract fun v2CatalogDao(): V2CatalogDao
    abstract fun v2TelemetryDao(): V2TelemetryDao
    abstract fun logoRegistryDao(): LogoRegistryDao
    abstract fun v3SyncDao(): V3SyncDao

    companion object {
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE channels ADD COLUMN country TEXT NOT NULL DEFAULT 'TR'")
                db.execSQL("ALTER TABLE channels ADD COLUMN contentType TEXT NOT NULL DEFAULT 'LIVE'")
                db.execSQL("ALTER TABLE channels ADD COLUMN feed TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE channels ADD COLUMN sourceName TEXT NOT NULL DEFAULT 'Yerleşik'")
                db.execSQL("ALTER TABLE channels ADD COLUMN qualityScore REAL NOT NULL DEFAULT 55.0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `stream_health` (
                        `url` TEXT NOT NULL,
                        `channelId` TEXT NOT NULL,
                        `sourceName` TEXT NOT NULL,
                        `lastCheckedAt` INTEGER NOT NULL,
                        `lastSuccessAt` INTEGER NOT NULL,
                        `successCount` INTEGER NOT NULL,
                        `failureCount` INTEGER NOT NULL,
                        `consecutiveFailures` INTEGER NOT NULL,
                        `lastHttpStatus` INTEGER NOT NULL,
                        `firstFrameTimeMs` INTEGER NOT NULL,
                        `avgBufferingMs` INTEGER NOT NULL,
                        `videoCodec` TEXT NOT NULL,
                        `audioCodec` TEXT NOT NULL,
                        `resolution` TEXT NOT NULL,
                        `width` INTEGER NOT NULL,
                        `height` INTEGER NOT NULL,
                        `bitrateBps` INTEGER NOT NULL,
                        `sourceReliability` REAL NOT NULL,
                        `geoStatus` TEXT NOT NULL,
                        `qualityScore` REAL NOT NULL,
                        `circuitOpenUntil` INTEGER NOT NULL,
                        `lastErrorReason` TEXT NOT NULL,
                        PRIMARY KEY(`url`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `source_caches` (
                        `url` TEXT NOT NULL,
                        `sourceName` TEXT NOT NULL,
                        `etag` TEXT,
                        `lastModified` TEXT,
                        `lastFetchedAt` INTEGER NOT NULL,
                        `lastStatusCode` INTEGER NOT NULL,
                        `itemCount` INTEGER NOT NULL,
                        `contentHash` TEXT NOT NULL,
                        `isHealthy` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        PRIMARY KEY(`url`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `stream_health` ADD COLUMN `healthState` TEXT NOT NULL DEFAULT 'UNKNOWN'")
                db.execSQL("ALTER TABLE `stream_health` ADD COLUMN `retryAfterUntil` INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `source_registry` (
                        `sourceId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `priority` INTEGER NOT NULL,
                        `reliability` REAL NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `isGlobalPool` INTEGER NOT NULL,
                        `lastSyncAt` INTEGER NOT NULL,
                        `lastStatusCode` INTEGER NOT NULL,
                        `itemCount` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        PRIMARY KEY(`sourceId`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `stream_candidates` (
                        `candidateUrl` TEXT NOT NULL,
                        `channelId` TEXT NOT NULL,
                        `sourceName` TEXT NOT NULL,
                        `protocol` TEXT NOT NULL,
                        `isPrimary` INTEGER NOT NULL,
                        `isDisabled` INTEGER NOT NULL,
                        `disableReason` TEXT NOT NULL,
                        `priorityOrder` INTEGER NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`candidateUrl`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playback_sessions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` TEXT NOT NULL,
                        `streamUrl` TEXT NOT NULL,
                        `startedAt` INTEGER NOT NULL,
                        `endedAt` INTEGER NOT NULL,
                        `firstFrameMs` INTEGER NOT NULL,
                        `bufferingCount` INTEGER NOT NULL,
                        `totalBufferingMs` INTEGER NOT NULL,
                        `resolution` TEXT NOT NULL,
                        `bitrateBps` INTEGER NOT NULL,
                        `deviceFormFactor` TEXT NOT NULL,
                        `endedCleanly` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `playback_errors` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` TEXT NOT NULL,
                        `streamUrl` TEXT NOT NULL,
                        `errorCode` INTEGER NOT NULL,
                        `httpStatus` INTEGER NOT NULL,
                        `errorCategory` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `occurredAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `channel_aliases` (
                        `aliasKey` TEXT NOT NULL,
                        `canonicalChannelId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `confidence` REAL NOT NULL,
                        `isAmbiguous` INTEGER NOT NULL,
                        `needsManualReview` INTEGER NOT NULL,
                        PRIMARY KEY(`aliasKey`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `channel_categories` (
                        `categoryId` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `channelCount` INTEGER NOT NULL,
                        PRIMARY KEY(`categoryId`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `favorites` (
                        `channelId` TEXT NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`channelId`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `watch_history` (
                        `channelId` TEXT NOT NULL,
                        `lastWatchedAt` INTEGER NOT NULL,
                        `watchCount` INTEGER NOT NULL,
                        `lastStreamUrl` TEXT NOT NULL,
                        PRIMARY KEY(`channelId`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `device_profiles` (
                        `id` TEXT NOT NULL,
                        `formFactor` TEXT NOT NULL,
                        `sdkInt` INTEGER NOT NULL,
                        `totalRamMb` INTEGER NOT NULL,
                        `hardwareCodecs` TEXT NOT NULL,
                        `softwareCodecs` TEXT NOT NULL,
                        `screenResolution` TEXT NOT NULL,
                        `networkType` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `verified_logos` (
                        `channelId` TEXT NOT NULL,
                        `canonicalIptvOrgId` TEXT NOT NULL,
                        `feedId` TEXT NOT NULL,
                        `country` TEXT NOT NULL,
                        `activeLogoUrl` TEXT NOT NULL,
                        `lastWorkingLogoUrl` TEXT NOT NULL,
                        `candidateUrls` TEXT NOT NULL,
                        `format` TEXT NOT NULL,
                        `sourceKind` TEXT NOT NULL,
                        `isInUse` INTEGER NOT NULL,
                        `isVerified` INTEGER NOT NULL,
                        `lastHttpStatus` INTEGER NOT NULL,
                        `failureCount` INTEGER NOT NULL,
                        `lastCheckedAt` INTEGER NOT NULL,
                        `lastVerifiedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`channelId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `channels` ADD COLUMN `streamStatus` TEXT NOT NULL DEFAULT 'VERIFYING'")
                db.execSQL("ALTER TABLE `channels` ADD COLUMN `officialWebUrl` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `channels` ADD COLUMN `sourceId` TEXT NOT NULL DEFAULT 'built_in'")
                db.execSQL("ALTER TABLE `channels` ADD COLUMN `lastUpdated` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `channels` ADD COLUMN `verificationStatus` TEXT NOT NULL DEFAULT 'UNVERIFIED'")
                db.execSQL("ALTER TABLE `channels` ADD COLUMN `isNewDiscovery` INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE `stream_candidates` ADD COLUMN `sourceId` TEXT NOT NULL DEFAULT 'unknown'")
                db.execSQL("ALTER TABLE `stream_candidates` ADD COLUMN `lastUpdated` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `stream_candidates` ADD COLUMN `verificationStatus` TEXT NOT NULL DEFAULT 'UNVERIFIED'")
                db.execSQL("ALTER TABLE `stream_candidates` ADD COLUMN `bitrateBps` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `stream_candidates` ADD COLUMN `resolution` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `stream_candidates` ADD COLUMN `codec` TEXT NOT NULL DEFAULT ''")

                db.execSQL("ALTER TABLE `stream_health` ADD COLUMN `uptimeRatio` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `stream_health` ADD COLUMN `deviceCompatibilityScore` REAL NOT NULL DEFAULT 100.0")
                db.execSQL("ALTER TABLE `stream_health` ADD COLUMN `lastUpdated` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `stream_health` ADD COLUMN `sourceId` TEXT NOT NULL DEFAULT 'unknown'")
                db.execSQL("ALTER TABLE `stream_health` ADD COLUMN `verificationStatus` TEXT NOT NULL DEFAULT 'UNVERIFIED'")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `channel_sources` (
                        `id` TEXT NOT NULL,
                        `channelId` TEXT NOT NULL,
                        `sourceId` TEXT NOT NULL,
                        `sourceName` TEXT NOT NULL,
                        `externalChannelId` TEXT NOT NULL,
                        `feed` TEXT NOT NULL,
                        `lastUpdated` INTEGER NOT NULL,
                        `verificationStatus` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `stream_playback_tests` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `channelId` TEXT NOT NULL,
                        `streamUrl` TEXT NOT NULL,
                        `stageReached` INTEGER NOT NULL,
                        `stageName` TEXT NOT NULL,
                        `dnsResolved` INTEGER NOT NULL,
                        `httpStatus` INTEGER NOT NULL,
                        `manifestValid` INTEGER NOT NULL,
                        `mediaPlaylistValid` INTEGER NOT NULL,
                        `segmentBytesRead` INTEGER NOT NULL,
                        `resolution` TEXT NOT NULL,
                        `videoCodec` TEXT NOT NULL,
                        `audioCodec` TEXT NOT NULL,
                        `firstFrameMs` INTEGER NOT NULL,
                        `bufferingCount` INTEGER NOT NULL,
                        `succeeded` INTEGER NOT NULL,
                        `errorReason` TEXT NOT NULL,
                        `sourceId` TEXT NOT NULL,
                        `lastUpdated` INTEGER NOT NULL,
                        `verificationStatus` TEXT NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `source_sync_history` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `sourceId` TEXT NOT NULL,
                        `sourceName` TEXT NOT NULL,
                        `generatedAt` TEXT NOT NULL,
                        `syncedAt` INTEGER NOT NULL,
                        `channelsTotal` INTEGER NOT NULL,
                        `newlyDiscovered` INTEGER NOT NULL,
                        `updatedCount` INTEGER NOT NULL,
                        `failedCount` INTEGER NOT NULL,
                        `httpStatus` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `succeeded` INTEGER NOT NULL,
                        `errorMessage` TEXT NOT NULL,
                        `lastUpdated` INTEGER NOT NULL,
                        `verificationStatus` TEXT NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `regional_availability` (
                        `channelId` TEXT NOT NULL,
                        `country` TEXT NOT NULL,
                        `isGeoBlocked` INTEGER NOT NULL,
                        `allowedRegions` TEXT NOT NULL,
                        `blockedRegions` TEXT NOT NULL,
                        `sourceId` TEXT NOT NULL,
                        `lastUpdated` INTEGER NOT NULL,
                        `verificationStatus` TEXT NOT NULL,
                        PRIMARY KEY(`channelId`)
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "iptv_database"
                )
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
