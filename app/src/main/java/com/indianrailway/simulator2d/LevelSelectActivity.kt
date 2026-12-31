package com.indianrailway.simulator2d

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.indianrailway.simulator2d.LevelManager.GameMode
import com.indianrailway.simulator2d.LevelManager.LevelConfig
import com.indianrailway.simulator2d.LevelManager.TimeOfDay
import com.indianrailway.simulator2d.LevelManager.WeatherType
import com.indianrailway.simulator2d.databinding.ActivityLevelSelectBinding

/**
 * Hosts the Game Modes selector, all 50 progressive Indian Railway level cards,
 * and the Free Drive route/weather/time configurator using ViewBinding.
 */
class LevelSelectActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLevelSelectBinding
    private lateinit var saveManager: GameSaveManager
    private lateinit var levels: List<LevelConfig>
    private var selectedMode: GameMode = GameMode.CAREER
    private var catalog: List<Train> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLevelSelectBinding.inflate(layoutInflater)
        setContentView(binding.root)

        saveManager = GameSaveManager(this)
        levels = LevelManager.getAllLevels()

        binding.btnLevelsBack.setOnClickListener {
            finish()
            UiEffects.applyTransition(this)
        }

        setupModeButtons()
        setupLevelsGrid()
        setupFreeDrivePanel()

        val initial = intent.getStringExtra(EXTRA_INITIAL_TAB)
        if ("FREE_DRIVE" == initial) {
            selectMode(GameMode.FREE_DRIVE)
        } else {
            selectMode(GameMode.CAREER)
        }
    }

    private fun setupModeButtons() {
        binding.btnModeCareer.setOnClickListener { selectMode(GameMode.CAREER) }
        binding.btnModeRealLife.setOnClickListener { selectMode(GameMode.REAL_LIFE) }
        binding.btnModeFreeDrive.setOnClickListener { selectMode(GameMode.FREE_DRIVE) }
        binding.btnModeCargo.setOnClickListener { selectMode(GameMode.CARGO_DELIVERY) }
        binding.btnModePassenger.setOnClickListener { selectMode(GameMode.PASSENGER_TRANSPORT) }
        binding.btnModeTime.setOnClickListener { selectMode(GameMode.TIME_CHALLENGE) }
        binding.btnModeEndless.setOnClickListener {
            val intent = Intent(this, GameActivity::class.java).apply {
                putExtra(GameActivity.EXTRA_LEVEL_NUM, saveManager.getHighestUnlockedLevel().coerceAtMost(LevelManager.TOTAL_LEVELS))
                putExtra(GameActivity.EXTRA_GAME_MODE, GameMode.ENDLESS.name)
            }
            startActivity(intent)
            UiEffects.applyTransition(this)
        }

        UiEffects.applyPressAnimation(
            binding.btnLevelsBack, binding.btnModeCareer, binding.btnModeRealLife,
            binding.btnModeFreeDrive, binding.btnModeCargo, binding.btnModePassenger,
            binding.btnModeTime, binding.btnModeEndless
        )
    }

    private fun selectMode(mode: GameMode) {
        selectedMode = mode
        binding.tvSelectedModeDesc.text = "${mode.title} — ${mode.description}"
        updateModeButtonHighlight(mode)
        if (mode == GameMode.FREE_DRIVE) {
            binding.rvLevelsGrid.visibility = View.GONE
            binding.layoutFreeDriveConfig.visibility = View.VISIBLE
        } else {
            binding.rvLevelsGrid.visibility = View.VISIBLE
            binding.layoutFreeDriveConfig.visibility = View.GONE
            binding.rvLevelsGrid.adapter?.notifyDataSetChanged()
        }
    }

    private fun updateModeButtonHighlight(mode: GameMode) {
        val buttons = arrayOf(
            binding.btnModeCareer, binding.btnModeRealLife, binding.btnModeFreeDrive,
            binding.btnModeCargo, binding.btnModePassenger, binding.btnModeTime
        )
        val modes = arrayOf(
            GameMode.CAREER, GameMode.REAL_LIFE, GameMode.FREE_DRIVE,
            GameMode.CARGO_DELIVERY, GameMode.PASSENGER_TRANSPORT, GameMode.TIME_CHALLENGE
        )
        for (i in buttons.indices) {
            val active = modes[i] == mode
            buttons[i].setBackgroundResource(if (active) R.drawable.button_primary else R.drawable.button_secondary)
            buttons[i].setTextColor(getColor(if (active) R.color.on_primary else R.color.text_white))
        }
    }

    private fun setupLevelsGrid() {
        val cols = if (resources.configuration.screenWidthDp >= 600) 3 else 2
        binding.rvLevelsGrid.layoutManager = GridLayoutManager(this, cols)
        binding.rvLevelsGrid.adapter = LevelAdapter()
    }

    private fun setupFreeDrivePanel() {
        val routes = arrayOf(
            "Level 1: Rajkot – Wankaner",
            "Level 4: Ahmedabad – Vadodara",
            "Level 7: Mumbai – Pune",
            "Level 8: Delhi – Jaipur",
            "Level 9: Chennai – Bengaluru",
            "Level 10: Kalka – Shimla Mountain",
            "Level 11: Delhi – Agra",
            "Level 30: New Delhi – Mumbai Central",
            "Level 31: Jammu – Banihal Snow Pass",
            "Level 41: Varanasi – New Delhi Sprint",
            "Level 50: Dibrugarh – Kanyakumari"
        )
        val routeLevelNumbers = intArrayOf(1, 4, 7, 8, 9, 10, 11, 30, 31, 41, 50)

        binding.spinnerFreeRoute.adapter =
            ArrayAdapter(this, R.layout.item_spinner_selected, routes).apply {
                setDropDownViewResource(R.layout.item_spinner_dropdown)
            }

        refreshFreeDriveTrainsSpinner()

        val weathers = arrayOf("CLEAR", "RAIN", "FOG", "STORM", "SNOW")
        binding.spinnerFreeWeather.adapter =
            ArrayAdapter(this, R.layout.item_spinner_selected, weathers).apply {
                setDropDownViewResource(R.layout.item_spinner_dropdown)
            }

        val times = arrayOf("DAY", "SUNSET", "NIGHT", "DYNAMIC")
        binding.spinnerFreeTime.adapter =
            ArrayAdapter(this, R.layout.item_spinner_selected, times).apply {
                setDropDownViewResource(R.layout.item_spinner_dropdown)
            }

        UiEffects.applyPressAnimation(binding.btnStartFreeDrive)
        binding.btnStartFreeDrive.setOnClickListener {
            if (catalog.isEmpty()) return@setOnClickListener
            val chosenTrainIdx = binding.spinnerFreeTrain.selectedItemPosition.coerceIn(0, catalog.lastIndex)
            val chosenTrain = catalog[chosenTrainIdx]
            if (!saveManager.isTrainUnlocked(chosenTrain.id)) {
                Toast.makeText(this, "Unlock ${chosenTrain.name} in Garage first!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val routeIdx = binding.spinnerFreeRoute.selectedItemPosition.coerceIn(0, routeLevelNumbers.lastIndex)
            val weatherIdx = binding.spinnerFreeWeather.selectedItemPosition.coerceIn(0, weathers.lastIndex)
            val timeIdx = binding.spinnerFreeTime.selectedItemPosition.coerceIn(0, times.lastIndex)

            val lvlNum = routeLevelNumbers[routeIdx]
            val intent = Intent(this, GameActivity::class.java).apply {
                putExtra(GameActivity.EXTRA_LEVEL_NUM, lvlNum)
                putExtra(GameActivity.EXTRA_GAME_MODE, GameMode.FREE_DRIVE.name)
                putExtra(GameActivity.EXTRA_TRAIN_ID, chosenTrain.id)
                putExtra(GameActivity.EXTRA_WEATHER, WeatherType.valueOf(weathers[weatherIdx]).name)
                putExtra(GameActivity.EXTRA_TIME, TimeOfDay.valueOf(times[timeIdx]).name)
            }
            startActivity(intent)
            UiEffects.applyTransition(this)
        }
    }

    private fun refreshFreeDriveTrainsSpinner() {
        val prevSel = binding.spinnerFreeTrain.selectedItemPosition.coerceAtLeast(0)
        catalog = Train.getCatalog()
        val trainNames = catalog.map { t ->
            val owned = saveManager.isTrainUnlocked(t.id)
            if (owned) "${t.name} (${t.locoCode})" else "${t.name} (${getString(R.string.locked)})"
        }
        binding.spinnerFreeTrain.adapter =
            ArrayAdapter(this, R.layout.item_spinner_selected, trainNames).apply {
                setDropDownViewResource(R.layout.item_spinner_dropdown)
            }
        if (catalog.isNotEmpty()) {
            val activeIdx = catalog.indexOfFirst { it.id == saveManager.getSelectedTrainId() }
            val restoreIdx = if (prevSel in catalog.indices) prevSel else activeIdx.coerceAtLeast(0)
            binding.spinnerFreeTrain.setSelection(restoreIdx)
        }
    }

    private inner class LevelAdapter : RecyclerView.Adapter<LevelAdapter.VH>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_level_card, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(h: VH, pos: Int) {
            val cfg = levels[pos]
            val highest = saveManager.getHighestUnlockedLevel()
            val unlocked = cfg.levelNumber <= highest
            val stars = saveManager.getLevelStars(cfg.levelNumber)

            h.tvNum.text = getString(R.string.level_number, cfg.levelNumber)
            h.tvRoute.text = cfg.getRouteDisplay()
            h.tvTitle.text = cfg.challengeTitle
            h.tvMeta.text = getString(R.string.level_meta, cfg.totalDistanceMeters / 1000f, cfg.baseSpeedLimitKmh)

            h.pbStars.progress = if (unlocked) stars else 0
            if (!unlocked) {
                h.layoutStars.visibility = View.GONE
                h.tvStars.visibility = View.VISIBLE
                h.tvStars.setText(R.string.locked)
                h.itemView.alpha = 0.55f
                h.itemView.setBackgroundResource(R.drawable.bg_card_locked)
            } else {
                h.layoutStars.visibility = View.VISIBLE
                h.tvStars.visibility = View.GONE
                h.ivStar1.alpha = if (stars >= 1) 1.0f else 0.25f
                h.ivStar2.alpha = if (stars >= 2) 1.0f else 0.25f
                h.ivStar3.alpha = if (stars >= 3) 1.0f else 0.25f
                h.itemView.alpha = 1.0f
                h.itemView.setBackgroundResource(if (stars > 0) R.drawable.bg_card_complete else R.drawable.bg_card_progress)
            }

            h.itemView.setOnClickListener {
                if (!unlocked) {
                    Toast.makeText(
                        this@LevelSelectActivity,
                        getString(R.string.level_locked_toast, cfg.levelNumber - 1),
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setOnClickListener
                }
                val intent = Intent(this@LevelSelectActivity, GameActivity::class.java).apply {
                    putExtra(GameActivity.EXTRA_LEVEL_NUM, cfg.levelNumber)
                    putExtra(GameActivity.EXTRA_GAME_MODE, selectedMode.name)
                }
                startActivity(intent)
                UiEffects.applyTransition(this@LevelSelectActivity)
            }
        }

        override fun getItemCount(): Int = levels.size

        inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val tvNum: TextView = itemView.findViewById(R.id.tvLevelNum)
            val tvRoute: TextView = itemView.findViewById(R.id.tvLevelRoute)
            val tvTitle: TextView = itemView.findViewById(R.id.tvLevelTitle)
            val tvMeta: TextView = itemView.findViewById(R.id.tvLevelMeta)
            val tvStars: TextView = itemView.findViewById(R.id.tvLevelStars)
            val layoutStars: View = itemView.findViewById(R.id.layoutLevelStars)
            val ivStar1: ImageView = itemView.findViewById(R.id.ivLevelStar1)
            val ivStar2: ImageView = itemView.findViewById(R.id.ivLevelStar2)
            val ivStar3: ImageView = itemView.findViewById(R.id.ivLevelStar3)
            val pbStars: ProgressBar = itemView.findViewById(R.id.pbLevelStars)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshFreeDriveTrainsSpinner()
        binding.rvLevelsGrid.adapter?.notifyDataSetChanged()
    }

    companion object {
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }
}

// Route level card lock states, star ratings, and difficulty preview notes
