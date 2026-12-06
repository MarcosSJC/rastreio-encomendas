package com.rastreio.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [PacoteEntity::class, EventoEntity::class, AvisoEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun pacotes(): PacoteDao
    abstract fun avisos(): AvisoDao

    companion object {
        fun criar(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "rastreio.db")
                .addMigrations(DE_1_PARA_2)
                .build()

        /** Versão 1.1: compras vindas das contas das lojas (pedido, código da transportadora, link de rastreio). */
        private val DE_1_PARA_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE pacotes ADD COLUMN pedido TEXT")
                db.execSQL("ALTER TABLE pacotes ADD COLUMN rastreio TEXT")
                db.execSQL("ALTER TABLE pacotes ADD COLUMN linkRastreio TEXT")
            }
        }
    }
}
