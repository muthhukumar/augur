package com.muthukumar.augur.core.data

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import com.google.protobuf.InvalidProtocolBufferException
import com.muthukumar.augur.core.data.settings.AugurSettings
import com.muthukumar.augur.engine.RowConfig
import java.io.InputStream
import java.io.OutputStream

object AugurSettingsSerializer : Serializer<AugurSettings> {
    override val defaultValue: AugurSettings = AugurSettings.getDefaultInstance()

    override suspend fun readFrom(input: InputStream): AugurSettings =
        try {
            AugurSettings.parseFrom(input)
        } catch (e: InvalidProtocolBufferException) {
            throw CorruptionException("Cannot read augur settings", e)
        }

    override suspend fun writeTo(t: AugurSettings, output: OutputStream) = t.writeTo(output)
}

typealias SettingsStore = DataStore<AugurSettings>

/** How much better an app must be to take another's slot in the row (`RowConfig.stickiness`). */
fun AugurSettings.stickiness(): Double = rowStickiness.takeIf { it > 0 } ?: RowConfig().stickiness
