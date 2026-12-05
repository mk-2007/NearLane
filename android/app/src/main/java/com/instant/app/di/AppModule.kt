package com.instant.app.di

import android.content.Context
import androidx.room.Room
import com.instant.connectivity.LocalTransportLink
import com.instant.connectivity.TransportNegotiator
import com.instant.connectivity.ble.BleControlTransportLink
import com.instant.connectivity.hotspot.LocalHotspotTransportLink
import com.instant.connectivity.wifidirect.WifiDirectTransportLink
import com.instant.data.room.InstantDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): InstantDatabase =
        Room.databaseBuilder(context, InstantDatabase::class.java, "instant.db")
            // No sensitive-field encryption library is bundled in this sample; the PRD's
            // "Room with encrypted sensitive fields" requirement should be satisfied with
            // SQLCipher or Jetpack Security's EncryptedFile/Room support before shipping —
            // tracked as an open item in app/README.md, not silently skipped here.
            .build()

    @Provides
    @Singleton
    fun provideWifiP2pManager(@ApplicationContext context: Context): android.net.wifi.p2p.WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? android.net.wifi.p2p.WifiP2pManager

    @Provides
    @Singleton
    fun provideTransportNegotiator(
        wifiDirect: WifiDirectTransportLink,
        hotspot: LocalHotspotTransportLink,
        ble: BleControlTransportLink
    ): TransportNegotiator = TransportNegotiator(listOf(wifiDirect, hotspot, ble))
}
