package com.muthukumar.augur.core.data

import android.content.Context

internal fun openDatabase(context: Context): AugurDatabase = EncryptedDatabase.open(context, DatabaseKey(context).passphrase())
