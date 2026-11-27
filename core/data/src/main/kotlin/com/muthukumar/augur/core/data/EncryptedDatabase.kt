package com.muthukumar.augur.core.data

import android.content.Context
import androidx.room.Room
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/** Opens `augur.db` through SQLCipher. */
object EncryptedDatabase {
    init { System.loadLibrary("sqlcipher") }

    fun open(context: Context, passphrase: ByteArray, name: String = AugurDatabase.NAME): AugurDatabase =
        Room.databaseBuilder(context, AugurDatabase::class.java, name)
            .openHelperFactory(SupportOpenHelperFactory(passphrase))
            .build()
}
