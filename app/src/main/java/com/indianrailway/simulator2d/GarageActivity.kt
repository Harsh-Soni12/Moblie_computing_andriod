package com.indianrailway.simulator2d

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.indianrailway.simulator2d.databinding.ActivityGarageBinding
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Locomotive Store & Garage Activity using ViewBinding and unified card states.
 */
class GarageActivity : AppCompatActivity() {

    private data class ShopSupplyItem(
        val key: String,
        val title: String,
        val description: String,
        val cost: Int,
        val isLocoBundle: Boolean
    )

    private lateinit var binding: ActivityGarageBinding
    private lateinit var saveManager: GameSaveManager
    private var soundManager: SoundManager? = null
    private lateinit var catalog: List<Train>
    private lateinit var displayedTrain: Train
    private var previewLiveryIndex = 0
    private lateinit var adapter: TrainAdapter
    private lateinit var shopAdapter: ShopAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityGarageBinding.inflate(layoutInflater)
        setContentView(binding.root)

        saveManager = GameSaveManager(this)
        soundManager = SoundManager(this, saveManager)
        catalog = Train.getCatalog()
        displayedTrain = Train.findById(saveManager.getSelectedTrainId())
        previewLiveryIndex = saveManager.getTrainLivery(displayedTrain.id)

        bindViews()
        setupRecycler()
        setupShopRecycler()
        refreshDetailPanel()

        switchTab(intent.getBooleanExtra(EXTRA_OPEN_SHOP_TAB, false))
    }

    private fun bindViews() {
        binding.btnGarageBack.setOnClickListener {
            finish()
            UiEffects.applyTransition(this)
        }
        binding.btnTabLocos.setOnClickListener { switchTab(false) }
        binding.btnTabShop.setOnClickListener { switchTab(true) }

        binding.btnGarageSelectUnlock.setOnClickListener {
            if (saveManager.isTrainUnlocked(displayedTrain.id)) {
                saveManager.setSelectedTrainId(displayedTrain.id)
                Toast.makeText(this, "${displayedTrain.name} selected for duty!", Toast.LENGTH_SHORT).show()
                refreshDetailPanel()
                adapter.notifyDataSetChanged()
            } else {
                confirmBuyLocomotive(displayedTrain)
            }
        }

        binding.btnUpgSpeed.setOnClickListener { performUpgrade("speed", getString(R.string.stat_speed)) }
        binding.btnUpgAccel.setOnClickListener { performUpgrade("accel", getString(R.string.stat_accel)) }
        binding.btnUpgBrake.setOnClickListener { performUpgrade("brake", getString(R.string.stat_brake)) }

        UiEffects.applyPressAnimation(
            binding.btnGarageBack,
            binding.btnTabLocos, binding.btnTabShop, binding.btnGarageSelectUnlock,
            binding.btnUpgSpeed, binding.btnUpgAccel, binding.btnUpgBrake,
            binding.btnGarageCustomize, binding.btnGarageBuyLivery
        )

        binding.btnGarageCustomize.setOnClickListener {
            previewLiveryIndex = (previewLiveryIndex + 1) % 4
            refreshDetailPanel()
        }

        binding.btnGarageBuyLivery.setOnClickListener {
            if (!saveManager.isTrainUnlocked(displayedTrain.id)) {
                Toast.makeText(this, "Buy this locomotive first to equip liveries!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (saveManager.isLiveryOwned(displayedTrain.id, previewLiveryIndex)) {
                saveManager.setTrainLivery(displayedTrain.id, previewLiveryIndex)
                soundManager?.playStationChime()
                Toast.makeText(this, "${LIVERY_NAMES[previewLiveryIndex]} equipped!", Toast.LENGTH_SHORT).show()
            } else {
                val cost = saveManager.getLiveryCost(previewLiveryIndex)
                if (saveManager.buyTrainLivery(displayedTrain.id, previewLiveryIndex)) {
                    soundManager?.playStationChime()
                    Toast.makeText(this, "Bought & equipped ${LIVERY_NAMES[previewLiveryIndex]}!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Need $cost coins to buy this livery!", Toast.LENGTH_SHORT).show()
                }
            }
            refreshDetailPanel()
        }
    }

    private fun confirmBuyLocomotive(train: Train) {
        if (saveManager.getCoins() < train.unlockCost) {
            Toast.makeText(this, "Need ${train.unlockCost} coins! Complete missions or claim daily reward.", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this, R.style.ThemeOverlay_Irs_Dialog)
            .setTitle("Buy Locomotive")
            .setMessage("Buy ${train.name} (${train.locoCode}) for ${train.unlockCost} Coins?")
            .setPositiveButton(getString(R.string.action_buy, train.unlockCost)) { _, _ ->
                if (saveManager.unlockTrain(train)) {
                    saveManager.setSelectedTrainId(train.id)
                    soundManager?.playStationChime()
                    Toast.makeText(this, "Purchased ${train.name}!", Toast.LENGTH_LONG).show()
                    refreshDetailPanel()
                    adapter.notifyDataSetChanged()
                }
            }
            .setNegativeButton(R.string.exit_stay, null)
            .show()
    }

    private fun switchTab(showShop: Boolean) {
        binding.layoutLocosPanel.visibility = if (showShop) View.GONE else View.VISIBLE
        binding.rvSuppliesShop.visibility = if (showShop) View.VISIBLE else View.GONE

        binding.btnTabLocos.setBackgroundResource(if (showShop) R.drawable.button_secondary else R.drawable.button_primary)
        binding.btnTabLocos.setTextColor(getColor(if (showShop) R.color.text_white else R.color.on_primary))

        binding.btnTabShop.setBackgroundResource(if (showShop) R.drawable.button_primary else R.drawable.button_secondary)
        binding.btnTabShop.setTextColor(getColor(if (showShop) R.color.on_primary else R.color.text_white))

        if (showShop) {
            shopAdapter.notifyDataSetChanged()
        }
        binding.tvGarageCoins.text = saveManager.getCoins().toString()
    }

    private fun performUpgrade(statKey: String, label: String) {
        if (!saveManager.isTrainUnlocked(displayedTrain.id)) {
            Toast.makeText(this, "Buy this train before upgrading!", Toast.LENGTH_SHORT).show()
            return
        }
        val cur = saveManager.getTrainUpgradeLevel(displayedTrain.id, statKey)
        if (cur >= 5) {
            Toast.makeText(this, "$label is already MAXED!", Toast.LENGTH_SHORT).show()
            return
        }
        if (saveManager.upgradeTrainStat(displayedTrain.id, statKey)) {
            soundManager?.playStationChime()
            Toast.makeText(this, "$label upgraded to Level ${cur + 1}!", Toast.LENGTH_SHORT).show()
            refreshDetailPanel()
        } else {
            Toast.makeText(this, "Need ${saveManager.getUpgradeCost(cur)} coins!", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupRecycler() {
        binding.rvTrainCatalog.layoutManager = LinearLayoutManager(this, LinearLayoutManager.VERTICAL, false)
        adapter = TrainAdapter()
        binding.rvTrainCatalog.adapter = adapter
    }

    private fun setupShopRecycler() {
        val items = listOf(
            ShopSupplyItem(
                GameSaveManager.getEnergyPackKey(),
                "Diesel / OHE Energy Refill Pack",
                "Use anytime in-game (+ button) to restore +60% traction fuel/power.",
                120, false
            ),
            ShopSupplyItem(
                GameSaveManager.getBoosterPackKey(),
                "Turbo Traction Booster",
                "Automatically adds +18% traction torque on your next journey.",
                200, false
            ),
            ShopSupplyItem(
                GameSaveManager.getBrakeKitKey(),
                "Electro-Pneumatic Brake Kit",
                "Boosts braking smoothness & stopping power by +20% for 1 journey.",
                180, false
            ),
            ShopSupplyItem(
                GameSaveManager.getSanderKitKey(),
                "Monsoon Rail Sander Kit",
                "Prevents wheel-slip in Rain & Storm during Real Life Mode.",
                150, false
            ),
            ShopSupplyItem(
                "tune_up_bundle",
                "Active Loco Complete Tune-Up (+1 All Stats)",
                "Upgrades Speed, Acceleration, and Braking +1 level on your active locomotive.",
                480, true
            )
        )

        binding.rvSuppliesShop.layoutManager = LinearLayoutManager(this)
        shopAdapter = ShopAdapter(items)
        binding.rvSuppliesShop.adapter = shopAdapter
    }

    private fun refreshDetailPanel() {
        binding.tvGarageCoins.text = saveManager.getCoins().toString()
        binding.trainPreviewView.setTrain(displayedTrain, previewLiveryIndex)

        binding.tvGarageTrainName.text = "${displayedTrain.name} (${displayedTrain.locoCode})"
        val powerType = when {
            displayedTrain.isSteam -> " · Coal & Steam"
            displayedTrain.isElectric -> " · Electric OHE"
            else -> " · Diesel"
        }
        binding.tvGarageCategory.text = "${displayedTrain.category.label}$powerType"
        binding.tvGarageDesc.text = displayedTrain.description
        binding.tvGarageCapacity.text = if (displayedTrain.isCargo) {
            "Cargo Capacity: ${displayedTrain.capacity} Tonnes · ${displayedTrain.coachCount} Wagons"
        } else {
            "Passenger Capacity: ${displayedTrain.capacity} · ${displayedTrain.coachCount} Coaches"
        }

        val spdLvl = saveManager.getTrainUpgradeLevel(displayedTrain.id, "speed")
        val accLvl = saveManager.getTrainUpgradeLevel(displayedTrain.id, "accel")
        val brkLvl = saveManager.getTrainUpgradeLevel(displayedTrain.id, "brake")

        binding.pbSpeedRating.progress = displayedTrain.getRatingOutOf100Speed(spdLvl)
        binding.pbAccelRating.progress = displayedTrain.getRatingOutOf100Accel(accLvl)
        binding.pbBrakeRating.progress = displayedTrain.getRatingOutOf100Brake(brkLvl)

        binding.tvSpeedVal.text = "${displayedTrain.getEffectiveMaxSpeed(spdLvl).roundToInt()} km/h"
        binding.tvAccelVal.text = String.format(Locale.US, "Lv %d/5 · %.2f m/s²", accLvl, displayedTrain.getEffectiveAcceleration(accLvl))
        binding.tvBrakeVal.text = String.format(Locale.US, "Lv %d/5 · %.2f m/s²", brkLvl, displayedTrain.getEffectiveBraking(brkLvl))

        binding.btnUpgSpeed.text = if (spdLvl >= 5) getString(R.string.upgrade_spd_max) else getString(R.string.upgrade_spd_cost, saveManager.getUpgradeCost(spdLvl))
        binding.btnUpgAccel.text = if (accLvl >= 5) getString(R.string.upgrade_acc_max) else getString(R.string.upgrade_acc_cost, saveManager.getUpgradeCost(accLvl))
        binding.btnUpgBrake.text = if (brkLvl >= 5) getString(R.string.upgrade_brk_max) else getString(R.string.upgrade_brk_cost, saveManager.getUpgradeCost(brkLvl))

        val unlocked = saveManager.isTrainUnlocked(displayedTrain.id)
        val selected = displayedTrain.id == saveManager.getSelectedTrainId()
        when {
            selected -> {
                binding.btnGarageSelectUnlock.setText(R.string.garage_selected)
                binding.btnGarageSelectUnlock.setBackgroundResource(R.drawable.button_secondary)
                binding.btnGarageSelectUnlock.setTextColor(getColor(R.color.railway_green))
                binding.btnGarageSelectUnlock.isEnabled = false
            }
            unlocked -> {
                binding.btnGarageSelectUnlock.setText(R.string.garage_select_train)
                binding.btnGarageSelectUnlock.setBackgroundResource(R.drawable.button_secondary)
                binding.btnGarageSelectUnlock.setTextColor(getColor(R.color.text_white))
                binding.btnGarageSelectUnlock.isEnabled = true
            }
            else -> {
                binding.btnGarageSelectUnlock.text = getString(R.string.garage_buy_train, displayedTrain.unlockCost)
                binding.btnGarageSelectUnlock.setBackgroundResource(R.drawable.button_primary)
                binding.btnGarageSelectUnlock.setTextColor(getColor(R.color.on_primary))
                binding.btnGarageSelectUnlock.isEnabled = true
            }
        }

        binding.btnGarageCustomize.text = LIVERY_NAMES[previewLiveryIndex % LIVERY_NAMES.size].substringBefore(" ")
        val equippedLivery = saveManager.getTrainLivery(displayedTrain.id)
        when {
            !unlocked -> {
                binding.btnGarageBuyLivery.setText(R.string.livery_locked)
                binding.btnGarageBuyLivery.isEnabled = false
            }
            saveManager.isLiveryOwned(displayedTrain.id, previewLiveryIndex) -> {
                if (equippedLivery == previewLiveryIndex) {
                    binding.btnGarageBuyLivery.setText(R.string.livery_equipped)
                    binding.btnGarageBuyLivery.isEnabled = false
                } else {
                    binding.btnGarageBuyLivery.setText(R.string.livery_equip)
                    binding.btnGarageBuyLivery.isEnabled = true
                }
            }
            else -> {
                binding.btnGarageBuyLivery.text = getString(R.string.livery_buy, saveManager.getLiveryCost(previewLiveryIndex))
                binding.btnGarageBuyLivery.isEnabled = true
            }
        }
    }

    private inner class TrainAdapter : RecyclerView.Adapter<TrainAdapter.VH>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_train_card, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(h: VH, pos: Int) {
            val t = catalog[pos]
            val unlocked = saveManager.isTrainUnlocked(t.id)
            val isSelected = t.id == saveManager.getSelectedTrainId()
            val isFocused = t.id == displayedTrain.id

            h.tvTitle.text = t.name
            h.tvSub.text = "${t.locoCode} · ${t.baseMaxSpeedKmh.roundToInt()} km/h"
            h.tvStatus.text = when {
                isSelected -> getString(R.string.status_active)
                unlocked -> getString(R.string.status_owned)
                else -> getString(R.string.status_price, t.unlockCost)
            }
            h.tvStatus.setTextColor(
                getColor(
                    when {
                        isSelected -> R.color.railway_green
                        unlocked -> R.color.railway_blue_light
                        else -> R.color.signal_orange
                    }
                )
            )

            h.itemView.setBackgroundResource(
                when {
                    isFocused -> R.drawable.bg_panel_highlight
                    isSelected -> R.drawable.bg_card_complete
                    unlocked -> R.drawable.bg_card_progress
                    else -> R.drawable.bg_panel
                }
            )

            when {
                isSelected -> {
                    h.btnBuy.setText(R.string.action_active)
                    h.btnBuy.setBackgroundResource(R.drawable.button_secondary)
                    h.btnBuy.setTextColor(getColor(R.color.railway_green))
                    h.btnBuy.isEnabled = false
                }
                unlocked -> {
                    h.btnBuy.setText(R.string.action_select)
                    h.btnBuy.setBackgroundResource(R.drawable.button_secondary)
                    h.btnBuy.setTextColor(getColor(R.color.text_white))
                    h.btnBuy.isEnabled = true
                }
                else -> {
                    h.btnBuy.text = getString(R.string.action_buy, t.unlockCost)
                    h.btnBuy.setBackgroundResource(R.drawable.button_primary)
                    h.btnBuy.setTextColor(getColor(R.color.on_primary))
                    h.btnBuy.isEnabled = true
                }
            }

            h.btnBuy.setOnClickListener {
                displayedTrain = t
                previewLiveryIndex = saveManager.getTrainLivery(t.id)
                if (unlocked) {
                    saveManager.setSelectedTrainId(t.id)
                    Toast.makeText(this@GarageActivity, "${t.name} selected!", Toast.LENGTH_SHORT).show()
                    refreshDetailPanel()
                    notifyDataSetChanged()
                } else {
                    refreshDetailPanel()
                    notifyDataSetChanged()
                    confirmBuyLocomotive(t)
                }
            }

            h.itemView.setOnClickListener {
                displayedTrain = t
                previewLiveryIndex = saveManager.getTrainLivery(t.id)
                refreshDetailPanel()
                notifyDataSetChanged()
            }
        }

        override fun getItemCount(): Int = catalog.size

        inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val tvTitle: TextView = itemView.findViewById(R.id.tvItemTrainTitle)
            val tvSub: TextView = itemView.findViewById(R.id.tvItemTrainSub)
            val tvStatus: TextView = itemView.findViewById(R.id.tvItemTrainStatus)
            val btnBuy: Button = itemView.findViewById(R.id.btnItemTrainBuy)
        }
    }

    private inner class ShopAdapter(
        private val items: List<ShopSupplyItem>
    ) : RecyclerView.Adapter<ShopAdapter.VH>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_shop_card, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(h: VH, pos: Int) {
            val item = items[pos]
            h.tvTitle.text = item.title
            h.tvDesc.text = item.description
            h.btnBuy.text = getString(R.string.action_buy, item.cost)

            if (item.isLocoBundle) {
                val active = Train.findById(saveManager.getSelectedTrainId())
                h.tvOwned.text = getString(R.string.shop_for_loco, active.locoCode)
            } else {
                h.tvOwned.text = getString(R.string.shop_owned_count, getCountForKey(item.key))
            }

            h.btnBuy.setOnClickListener {
                if (item.isLocoBundle) {
                    val id = saveManager.getSelectedTrainId()
                    val s = saveManager.getTrainUpgradeLevel(id, "speed")
                    val a = saveManager.getTrainUpgradeLevel(id, "accel")
                    val b = saveManager.getTrainUpgradeLevel(id, "brake")
                    if (s >= 5 && a >= 5 && b >= 5) {
                        Toast.makeText(this@GarageActivity, "Active locomotive is already MAXED!", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    if (!saveManager.applyTuneUpBundle(id, item.cost)) {
                        Toast.makeText(this@GarageActivity, "Need ${item.cost} coins!", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    soundManager?.playStationChime()
                    Toast.makeText(this@GarageActivity, "Tune-Up applied to active locomotive!", Toast.LENGTH_SHORT).show()
                } else {
                    if (saveManager.buyShopPack(item.key, item.cost)) {
                        soundManager?.playStationChime()
                        Toast.makeText(this@GarageActivity, "Purchased ${item.title}!", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this@GarageActivity, "Need ${item.cost} coins!", Toast.LENGTH_SHORT).show()
                    }
                }
                binding.tvGarageCoins.text = saveManager.getCoins().toString()
                refreshDetailPanel()
                notifyDataSetChanged()
            }
        }

        private fun getCountForKey(key: String): Int = when (key) {
            GameSaveManager.getEnergyPackKey() -> saveManager.getEnergyPackCount()
            GameSaveManager.getBoosterPackKey() -> saveManager.getBoosterPackCount()
            GameSaveManager.getBrakeKitKey() -> saveManager.getBrakeKitCount()
            GameSaveManager.getSanderKitKey() -> saveManager.getSanderKitCount()
            else -> 0
        }

        override fun getItemCount(): Int = items.size

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val tvTitle: TextView = v.findViewById(R.id.tvShopItemTitle)
            val tvDesc: TextView = v.findViewById(R.id.tvShopItemDesc)
            val tvOwned: TextView = v.findViewById(R.id.tvShopItemOwned)
            val btnBuy: Button = v.findViewById(R.id.btnShopItemBuy)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        soundManager?.release()
        soundManager = null
    }

    companion object {
        const val EXTRA_OPEN_SHOP_TAB = "extra_open_shop_tab"
        private val LIVERY_NAMES = arrayOf(
            "Standard IR", "Heritage Crimson", "Royal Shatabdi", "Freight Emerald"
        )
    }
}

// Garage locomotive selection cards, upgrade tiers, and purchase validation notes
