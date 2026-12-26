package com.muthukumar.augur.core.data

import android.content.Context
import androidx.room.Room

/**
 * Debug builds open a plain `sim.db` when there is one: `tools/sim.py` puts an exported database there,
 * so home can be looked at in the simulator with real history. Release builds don't have this.
 */
internal fun openDatabase(context: Context): AugurDatabase =
    if (context.getDatabasePath(SIM).exists()) Room.databaseBuilder(context, AugurDatabase::class.java, SIM).build()
    else EncryptedDatabase.open(context, DatabaseKey(context).passphrase())

private const val SIM = "sim.db"
