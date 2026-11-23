package cn.karsonluos.agame.common

import android.os.Bundle
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.robining.games.ads.IAds
import com.robining.games.ads.nextgen.NextGenAdManager
import com.robining.games.frame.common.GameCenter
import com.robining.games.ipay.IPayManager
import com.robining.games.location.LocationModule
import com.robining.games.map.MapModule
import com.robining.games.ranking.RankingModule
import com.robining.games.trajectory.filter.TrajectoryProcessor

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        IAds.setProvider(NextGenAdManager)

        val report = buildString {
            appendLine("agame-common SDK Integration Check")
            appendLine("==================================")
            appendLine("IAds.hasProvider        : ${IAds.hasProvider}")
            appendLine("IPayManager.isRegistered: ${IPayManager.isRegistered}")
            appendLine("Map adapters (SPI)      : ${MapModule.availableAdapterIds.sorted()}")
            appendLine("Location adapters (SPI) : ${LocationModule.availableAdapterIds.sorted()}")
            appendLine("Ranking adapters (SPI)  : ${RankingModule.availableAdapterIds.sorted()}")
            appendLine("Trajectory state        : ${TrajectoryProcessor().currentMotionState}")
            appendLine("Miaozhi brand configured: ${!GameCenter.privacyPolicyUrl.isNullOrBlank()}")
            appendLine("Miaozhi catalog count   : ${GameCenter.recommendedApps.size}")
        }
        findViewById<TextView>(R.id.tv_status).text = report
    }
}
