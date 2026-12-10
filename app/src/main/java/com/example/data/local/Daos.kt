package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CandleDao {
    @Query("SELECT * FROM candles WHERE symbol = :symbol AND timeframe = :timeframe ORDER BY timestamp ASC LIMIT :limit")
    fun observeCandles(symbol: String, timeframe: String, limit: Int = 200): Flow<List<CandleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCandles(candles: List<CandleEntity>)
}

@Dao
interface SignalDao {
    @Query("SELECT * FROM signals ORDER BY createdAt DESC LIMIT 50")
    fun observeSignals(): Flow<List<SignalEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSignal(signal: SignalEntity)
}

@Dao
interface OrderDao {
    @Query("SELECT * FROM orders ORDER BY createdAt DESC")
    fun observeAllOrders(): Flow<List<OrderEntity>>

    @Query("SELECT * FROM orders WHERE accountMode = :accountMode ORDER BY createdAt DESC")
    fun observeOrdersByMode(accountMode: String): Flow<List<OrderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrder(order: OrderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrders(orders: List<OrderEntity>)
}

@Dao
interface BacktestDao {
    @Query("SELECT * FROM backtest_runs ORDER BY createdAt DESC LIMIT 30")
    fun observeBacktests(): Flow<List<BacktestRunEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBacktest(run: BacktestRunEntity)
}

@Dao
interface RiskConfigDao {
    @Query("SELECT * FROM risk_config WHERE id = 1")
    fun observeRiskConfig(): Flow<RiskConfigEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRiskConfig(config: RiskConfigEntity)
}

@Dao
interface StrategyConfigDao {
    @Query("SELECT * FROM strategy_configs ORDER BY expectedValue DESC")
    fun observeStrategies(): Flow<List<StrategyConfigEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStrategies(strategies: List<StrategyConfigEntity>)
}

@Dao
interface AuditEventDao {
    @Query("SELECT * FROM audit_events ORDER BY timestamp DESC LIMIT 120")
    fun observeAuditEvents(): Flow<List<AuditEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: AuditEventEntity)
}
