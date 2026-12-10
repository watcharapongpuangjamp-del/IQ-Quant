package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        CandleEntity::class,
        SignalEntity::class,
        OrderEntity::class,
        BacktestRunEntity::class,
        RiskConfigEntity::class,
        StrategyConfigEntity::class,
        AuditEventEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class TradingDatabase : RoomDatabase() {
    abstract fun candleDao(): CandleDao
    abstract fun signalDao(): SignalDao
    abstract fun orderDao(): OrderDao
    abstract fun backtestDao(): BacktestDao
    abstract fun riskConfigDao(): RiskConfigDao
    abstract fun strategyConfigDao(): StrategyConfigDao
    abstract fun auditEventDao(): AuditEventDao

    companion object {
        @Volatile
        private var INSTANCE: TradingDatabase? = null

        fun getInstance(context: Context): TradingDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    TradingDatabase::class.java,
                    "iq_quant_terminal.db",
                ).build().also { INSTANCE = it }
            }
        }
    }
}
