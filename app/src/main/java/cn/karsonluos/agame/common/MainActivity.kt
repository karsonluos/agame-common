package cn.karsonluos.agame.common

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.robining.games.ads.IAds
import com.robining.games.ads.nextgen.NextGenAdManager
import com.robining.games.frame.common.GameCenter
import com.robining.games.ipay.IPayManager
import com.robining.games.location.LocationModule
import com.robining.games.map.MapModule
import com.robining.games.map.MapRuntime
import com.robining.games.map.offline.OfflineMapRuntime
import com.robining.games.ranking.RankingModule
import com.robining.games.trajectory.filter.TrajectoryProcessor

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        IAds.setProvider(NextGenAdManager)
        OfflineMapRuntime.install(applicationContext, userAgent = "agame-common-demo/1.0")
        listOf("openfreemap", "osm").forEach { id ->
            runCatching { MapRuntime.initialize(applicationContext, adapterId = id) }
        }

        val integrationReport = buildString {
            appendLine("IAds.hasProvider        : ${IAds.hasProvider}")
            appendLine("IPayManager.isRegistered: ${IPayManager.isRegistered}")
            appendLine("Map adapters (SPI)      : ${MapModule.availableAdapterIds.sorted()}")
            appendLine("Location adapters (SPI) : ${LocationModule.availableAdapterIds.sorted()}")
            appendLine("Ranking adapters (SPI)  : ${RankingModule.availableAdapterIds.sorted()}")
            appendLine("Trajectory state        : ${TrajectoryProcessor().currentMotionState}")
            appendLine("Miaozhi brand configured: ${!GameCenter.privacyPolicyUrl.isNullOrBlank()}")
            appendLine("Miaozhi catalog count   : ${GameCenter.recommendedApps.size}")
        }

        setContent {
            SportUiDemoApp(
                window = window,
                integrationReport = integrationReport,
            )
        }
    }
}
