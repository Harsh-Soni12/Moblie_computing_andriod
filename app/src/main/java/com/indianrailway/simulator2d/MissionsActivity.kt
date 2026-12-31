package com.indianrailway.simulator2d

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.indianrailway.simulator2d.databinding.ActivityMissionsBinding
import kotlin.math.max
import kotlin.math.min

/**
 * Displays Daily Missions (with progress bars & claimable coin rewards) and Railway Achievements.
 */
class MissionsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMissionsBinding
    private lateinit var saveManager: GameSaveManager
    private var showAchievements = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMissionsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        saveManager = newSaveManager()
        binding.rvMissionsList.layoutManager = LinearLayoutManager(this)

        binding.btnMissionsBack.setOnClickListener {
            finish()
            UiEffects.applyTransition(this)
        }
        binding.btnTabDaily.setOnClickListener {
            showAchievements = false
            refreshList()
        }
        binding.btnTabAchievements.setOnClickListener {
            showAchievements = true
            refreshList()
        }

        UiEffects.applyPressAnimation(binding.btnMissionsBack, binding.btnTabDaily, binding.btnTabAchievements)

        val openTab = intent.getStringExtra("OPEN_TAB")
        showAchievements = "ACHIEVEMENTS" == openTab
        refreshList()
    }

    private fun newSaveManager() = GameSaveManager(this)

    private fun refreshList() {
        binding.tvMissionsCoins.text = saveManager.getCoins().toString()
        binding.btnTabDaily.setBackgroundResource(if (showAchievements) R.drawable.button_secondary else R.drawable.button_primary)
        binding.btnTabDaily.setTextColor(getColor(if (showAchievements) R.color.text_white else R.color.on_primary))
        binding.btnTabAchievements.setBackgroundResource(if (showAchievements) R.drawable.button_primary else R.drawable.button_secondary)
        binding.btnTabAchievements.setTextColor(getColor(if (showAchievements) R.color.on_primary else R.color.text_white))

        if (showAchievements) {
            binding.rvMissionsList.adapter = AchievementAdapter(MissionManager.getAchievements(saveManager))
        } else {
            binding.rvMissionsList.adapter = DailyAdapter(MissionManager.getDailyMissions(saveManager))
        }
    }

    private inner class DailyAdapter(
        private val items: List<MissionManager.DailyMission>
    ) : RecyclerView.Adapter<DailyAdapter.VH>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_mission_card, parent, false))

        override fun onBindViewHolder(h: VH, pos: Int) {
            val m = items[pos]
            h.tvTitle.text = m.title
            val cur = min(m.progress, m.target)
            h.tvDesc.text = getString(R.string.mission_progress_label, m.description, cur, m.target)
            h.pbProgress.max = max(1, m.target)
            h.pbProgress.progress = cur

            when {
                m.claimed -> {
                    h.btnClaim.setText(R.string.claimed)
                    h.btnClaim.setBackgroundResource(R.drawable.button_secondary)
                    h.btnClaim.setTextColor(getColor(R.color.text_secondary))
                    h.btnClaim.isEnabled = false
                    h.btnClaim.setOnClickListener(null)
                    h.itemView.setBackgroundResource(R.drawable.bg_card_complete)
                }
                m.progress >= m.target -> {
                    h.btnClaim.text = getString(R.string.claim_reward, m.rewardCoins)
                    h.btnClaim.setBackgroundResource(R.drawable.button_primary)
                    h.btnClaim.setTextColor(getColor(R.color.on_primary))
                    h.btnClaim.isEnabled = true
                    h.itemView.setBackgroundResource(R.drawable.bg_card_progress)
                    h.btnClaim.setOnClickListener {
                        if (saveManager.claimDailyMission(m.id, m.rewardCoins)) {
                            Toast.makeText(
                                this@MissionsActivity,
                                getString(R.string.coins_claimed_toast, m.rewardCoins),
                                Toast.LENGTH_SHORT
                            ).show()
                            refreshList()
                        }
                    }
                }
                else -> {
                    h.btnClaim.text = getString(R.string.coins_amount, m.rewardCoins)
                    h.btnClaim.setBackgroundResource(R.drawable.button_secondary)
                    h.btnClaim.setTextColor(getColor(R.color.text_secondary))
                    h.btnClaim.isEnabled = false
                    h.btnClaim.setOnClickListener(null)
                    h.itemView.setBackgroundResource(R.drawable.bg_panel)
                }
            }
        }

        override fun getItemCount(): Int = items.size

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val tvTitle: TextView = v.findViewById(R.id.tvMissionTitle)
            val tvDesc: TextView = v.findViewById(R.id.tvMissionDesc)
            val btnClaim: Button = v.findViewById(R.id.btnMissionAction)
            val pbProgress: ProgressBar = v.findViewById(R.id.pbMissionProgress)
        }
    }

    private inner class AchievementAdapter(
        private val items: List<MissionManager.Achievement>
    ) : RecyclerView.Adapter<AchievementAdapter.VH>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_mission_card, parent, false))

        override fun onBindViewHolder(h: VH, pos: Int) {
            val a = items[pos]
            h.tvTitle.text = a.title
            h.tvDesc.text = a.description
            h.pbProgress.max = 1
            h.pbProgress.progress = if (a.unlocked) 1 else 0
            h.btnClaim.text = if (a.unlocked) getString(R.string.unlocked_star) else getString(R.string.coins_amount, a.rewardCoins)
            h.btnClaim.setBackgroundResource(if (a.unlocked) R.drawable.button_primary else R.drawable.button_secondary)
            h.btnClaim.setTextColor(getColor(if (a.unlocked) R.color.on_primary else R.color.text_secondary))
            h.btnClaim.isEnabled = false
            h.itemView.setBackgroundResource(if (a.unlocked) R.drawable.bg_card_complete else R.drawable.bg_panel)
        }

        override fun getItemCount(): Int = items.size

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val tvTitle: TextView = v.findViewById(R.id.tvMissionTitle)
            val tvDesc: TextView = v.findViewById(R.id.tvMissionDesc)
            val btnClaim: Button = v.findViewById(R.id.btnMissionAction)
            val pbProgress: ProgressBar = v.findViewById(R.id.pbMissionProgress)
        }
    }
}

// Mission progress bar binding and reward claim button state notes
