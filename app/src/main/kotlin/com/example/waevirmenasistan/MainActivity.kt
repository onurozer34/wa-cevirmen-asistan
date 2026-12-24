package com.example.waevirmenasistan

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import com.example.waevirmenasistan.accessibility.WhatsAppTranslatorAccessibilityService
import com.example.waevirmenasistan.data.AiProvider
import com.example.waevirmenasistan.data.AppSettings
import com.example.waevirmenasistan.data.ReplyTone
import com.example.waevirmenasistan.data.SettingsRepository
import com.example.waevirmenasistan.data.SupportedChatApp
import com.example.waevirmenasistan.engine.LlmApiEngine
import com.example.waevirmenasistan.engine.WebsiteKnowledgeFetcher
import com.example.waevirmenasistan.update.GitHubUpdateChecker
import com.example.waevirmenasistan.update.RemoteReleaseInfo
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var repo: SettingsRepository
    private val executor = Executors.newFixedThreadPool(4)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var txtServiceStatusTitle: TextView
    private lateinit var txtServiceStatusDesc: TextView
    private lateinit var btnToggleActive: Button
    private lateinit var btnEnableAccess: Button
    private lateinit var btnOpenWhatsApp: Button
    private lateinit var appsGridContainer: LinearLayout

    private lateinit var spnProvider: Spinner
    private lateinit var customUrlContainer: LinearLayout
    private lateinit var edtCustomBaseUrl: EditText
    private lateinit var spnModel: Spinner
    private lateinit var edtCustomModel: EditText
    private lateinit var edtApiKey: EditText
    private lateinit var btnTestApi: Button

    private lateinit var edtBusinessName: EditText
    private lateinit var edtBusinessContext: EditText
    private lateinit var txtWebsiteStatus: TextView
    private lateinit var spnTone: Spinner
    private lateinit var swInstantClick: Switch

    private lateinit var txtFormStatus: TextView
    private lateinit var btnSaveSettings: Button
    private lateinit var txtVersionFooter: TextView
    private lateinit var txtOtaStatus: TextView
    private lateinit var btnOtaAction: Button

    private var currentModelSelection: String = ""
    private var cachedWebsiteKnowledge: String = ""
    private var cachedWebsiteUpdatedAt: Long = 0L
    private var currentVersionName: String = "2.4"
    private var currentVersionCode: Int = 15
    private var pendingRelease: RemoteReleaseInfo? = null
    private var waitingInstallPermission: Boolean = false
    private var isPopulatingForm: Boolean = false
    private var activeTestDialog: AlertDialog? = null
    private val selectedApps = LinkedHashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.parseColor("#1A1A1A")
        }
        setContentView(R.layout.activity_main)
        applyEdgeToEdgeInsets()

        repo = SettingsRepository(this)
        bindViews()
        applyVersionLabels()
        populateSpinners()
        val loaded = repo.load()
        loadIntoForm(loaded)
        setupActions()
        checkRemoteUpdate(manual = false)
        ensureBackgroundWebsiteSync(loaded)
    }

    override fun onResume() {
        super.onResume()
        refreshAccessibilityStatus()
        if (waitingInstallPermission && GitHubUpdateChecker.canInstallPackages(this)) {
            waitingInstallPermission = false
            pendingRelease?.let { downloadAndInstallUpdate(it) }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        activeTestDialog?.dismiss()
        activeTestDialog = null
        executor.shutdownNow()
    }

    private fun applyEdgeToEdgeInsets() {
        val headerBar = findViewById<View>(R.id.topHeaderBar)
        val scrollView = findViewById<View>(R.id.mainScrollView)
        val baseHdrLeft = headerBar.paddingLeft
        val baseHdrTop = headerBar.paddingTop
        val baseHdrRight = headerBar.paddingRight
        val baseHdrBottom = headerBar.paddingBottom
        val baseScrollLeft = scrollView.paddingLeft
        val baseScrollRight = scrollView.paddingRight
        val baseScrollBottom = scrollView.paddingBottom

        window.decorView.setOnApplyWindowInsetsListener { v, insets ->
            val (topInset, bottomInset, leftInset, rightInset) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                intArrayOf(bars.top, bars.bottom, bars.left, bars.right)
            } else {
                @Suppress("DEPRECATION")
                intArrayOf(
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetBottom,
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetRight
                )
            }
            headerBar.setPadding(
                baseHdrLeft + leftInset,
                baseHdrTop + topInset,
                baseHdrRight + rightInset,
                baseHdrBottom
            )
            scrollView.setPadding(
                baseScrollLeft + leftInset,
                scrollView.paddingTop,
                baseScrollRight + rightInset,
                baseScrollBottom + bottomInset
            )
            v.onApplyWindowInsets(insets)
        }
        window.decorView.requestApplyInsets()
    }

    private fun bindViews() {
        txtServiceStatusTitle = findViewById(R.id.txtServiceStatusTitle)
        txtServiceStatusDesc = findViewById(R.id.txtServiceStatusDesc)
        btnToggleActive = findViewById(R.id.btnToggleActive)
        btnEnableAccess = findViewById(R.id.btnEnableAccess)
        btnOpenWhatsApp = findViewById(R.id.btnOpenWhatsApp)
        appsGridContainer = findViewById(R.id.appsGridContainer)

        spnProvider = findViewById(R.id.spnProvider)
        customUrlContainer = findViewById(R.id.customUrlContainer)
        edtCustomBaseUrl = findViewById(R.id.edtCustomBaseUrl)
        spnModel = findViewById(R.id.spnModel)
        edtCustomModel = findViewById(R.id.edtCustomModel)
        edtApiKey = findViewById(R.id.edtApiKey)
        btnTestApi = findViewById(R.id.btnTestApi)

        edtBusinessName = findViewById(R.id.edtBusinessName)
        edtBusinessContext = findViewById(R.id.edtBusinessContext)
        txtWebsiteStatus = findViewById(R.id.txtWebsiteStatus)
        spnTone = findViewById(R.id.spnTone)
        swInstantClick = findViewById(R.id.swInstantClick)

        txtFormStatus = findViewById(R.id.txtFormStatus)
        btnSaveSettings = findViewById(R.id.btnSaveSettings)
        txtVersionFooter = findViewById(R.id.txtVersionFooter)
        txtOtaStatus = findViewById(R.id.txtOtaStatus)
        btnOtaAction = findViewById(R.id.btnOtaAction)
    }

    private fun applyVersionLabels() {
        runCatching {
            val pInfo = packageManager.getPackageInfo(packageName, 0)
            val vName = pInfo.versionName ?: "2.4"
            val vCode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                pInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pInfo.versionCode.toLong()
            }
            currentVersionName = vName
            currentVersionCode = vCode.toInt()
            txtVersionFooter.text = "Chat Translate • Sürüm $vName"
        }
    }

    private fun populateSpinners() {
        spnProvider.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            AiProvider.entries.map { it.label }
        )
        spnTone.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            ReplyTone.entries.map { it.label }
        )
    }

    private fun loadIntoForm(s: AppSettings) {
        isPopulatingForm = true
        currentModelSelection = s.model
        cachedWebsiteKnowledge = s.websiteKnowledge
        cachedWebsiteUpdatedAt = s.websiteUpdatedAt

        spnProvider.setSelection(AiProvider.entries.indexOf(s.provider).coerceAtLeast(0))
        edtCustomBaseUrl.setText(s.customBaseUrl)
        edtApiKey.setText(s.apiKey)
        edtBusinessName.setText(AppSettings.DEFAULT_BUSINESS_NAME)
        edtBusinessContext.setText(s.businessContext)
        spnTone.setSelection(ReplyTone.entries.indexOf(s.tone).coerceAtLeast(0))
        swInstantClick.isChecked = s.instantClickTranslate

        selectedApps.clear()
        selectedApps.addAll(s.enabledApps)
        renderSupportedAppsGrid()

        if (s.websiteKnowledge.isNotBlank()) {
            txtWebsiteStatus.visibility = View.VISIBLE
            txtWebsiteStatus.setTextColor(Color.parseColor("#69416F"))
            txtWebsiteStatus.text = "Web sitesi kalıcı hafızada hazır (${s.websiteKnowledge.length} karakter)."
        }

        syncProviderModels(s.provider, s.model)
        refreshAccessibilityStatus()
        isPopulatingForm = false
    }

    private fun syncProviderModels(provider: AiProvider, preferredModel: String?) {
        customUrlContainer.visibility = if (provider == AiProvider.CUSTOM) View.VISIBLE else View.GONE
        if (provider.models.isEmpty()) {
            spnModel.visibility = View.GONE
            edtCustomModel.visibility = View.VISIBLE
            edtCustomModel.setText(preferredModel?.ifBlank { provider.defaultModel } ?: provider.defaultModel)
        } else {
            spnModel.visibility = View.VISIBLE
            edtCustomModel.visibility = View.GONE
            spnModel.adapter = ArrayAdapter(
                this,
                android.R.layout.simple_spinner_dropdown_item,
                provider.models.map { it.second }
            )
            val idx = provider.models.indexOfFirst { it.first == preferredModel }
            spnModel.setSelection(if (idx >= 0) idx else 0)
        }
    }

    private fun collectForm(): AppSettings {
        val provider = AiProvider.entries[spnProvider.selectedItemPosition.coerceIn(0, AiProvider.entries.lastIndex)]
        val tone = ReplyTone.entries[spnTone.selectedItemPosition.coerceIn(0, ReplyTone.entries.lastIndex)]

        val model = if (provider.models.isEmpty()) {
            edtCustomModel.text.toString().trim().ifEmpty { provider.defaultModel }
        } else {
            val idx = spnModel.selectedItemPosition.coerceIn(0, provider.models.lastIndex)
            provider.models[idx].first
        }

        val contextNotes = edtBusinessContext.text.toString().trim()
            .ifEmpty { AppSettings.DEFAULT_BUSINESS_CONTEXT }

        return AppSettings(
            provider = provider,
            apiKey = edtApiKey.text.toString().trim(),
            model = model,
            customBaseUrl = edtCustomBaseUrl.text.toString().trim(),
            tone = tone,
            businessName = AppSettings.DEFAULT_BUSINESS_NAME,
            businessContext = contextNotes,
            websiteUrl = AppSettings.DEFAULT_WEBSITE_URL,
            websiteKnowledge = cachedWebsiteKnowledge,
            websiteUpdatedAt = cachedWebsiteUpdatedAt,
            instantClickTranslate = swInstantClick.isChecked,
            assistantActive = repo.isAssistantActive(),
            enabledApps = selectedApps.toSet()
        )
    }

    private fun renderSupportedAppsGrid() {
        appsGridContainer.removeAllViews()
        val density = resources.displayMetrics.density
        val rowHeightPx = (36 * density).toInt()
        val rowGapPx = (4 * density).toInt()
        val purpleTint = ColorStateList.valueOf(Color.parseColor("#69416F"))

        val apps = SupportedChatApp.entries
        for (i in apps.indices step 2) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    rowHeightPx
                ).apply {
                    if (i > 0) topMargin = rowGapPx
                }
            }
            for (j in 0..1) {
                val app = apps.getOrNull(i + j)
                if (app != null) {
                    val cb = CheckBox(this).apply {
                        text = app.label
                        textSize = 12f
                        setTextColor(Color.parseColor("#1A1A1A"))
                        buttonTintList = purpleTint
                        isChecked = selectedApps.contains(app.id)
                        maxLines = 1
                        layoutParams = LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            1f
                        ).apply {
                            if (j == 1) marginStart = (6 * density).toInt()
                        }
                        setOnCheckedChangeListener { _, checked ->
                            if (checked) {
                                selectedApps.add(app.id)
                            } else {
                                selectedApps.remove(app.id)
                            }
                            repo.saveEnabledApps(selectedApps)
                        }
                    }
                    row.addView(cb)
                } else {
                    val spacer = View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                    }
                    row.addView(spacer)
                }
            }
            appsGridContainer.addView(row)
        }
    }

    private fun openInstalledChatApp() {
        val candidates = SupportedChatApp.entries.filter { selectedApps.contains(it.id) }
            .ifEmpty { SupportedChatApp.entries }
        val installed = candidates.mapNotNull { app ->
            val launch = app.packages.firstNotNullOfOrNull { pkg ->
                packageManager.getLaunchIntentForPackage(pkg)
            }
            if (launch != null) app to launch else null
        }
        when {
            installed.isEmpty() -> {
                showStatus("Cihazda desteklenen bir sohbet uygulaması bulunamadı.", isError = true)
            }
            installed.size == 1 -> {
                val intent = installed.first().second.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            }
            else -> {
                val labels = installed.map { it.first.label }.toTypedArray()
                AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                    .setTitle("Sohbet Uygulaması Aç")
                    .setItems(labels) { _, which ->
                        val intent = installed[which].second.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(intent)
                    }
                    .setNegativeButton("İptal", null)
                    .show()
            }
        }
    }

    private fun setupActions() {
        spnProvider.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            private var initialized = false
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val prov = AiProvider.entries[position]
                if (!initialized) {
                    initialized = true
                    syncProviderModels(prov, currentModelSelection)
                } else {
                    syncProviderModels(prov, prov.defaultModel)
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        swInstantClick.setOnCheckedChangeListener { _, isChecked ->
            if (!isPopulatingForm) {
                repo.saveInstantClick(isChecked)
            }
        }

        btnToggleActive.setOnClickListener {
            if (!WhatsAppTranslatorAccessibilityService.isEnabled(this)) {
                showStatus("Önce Ayarlar butonundan Erişilebilirlik iznini açmalısınız.", isError = true)
                WhatsAppTranslatorAccessibilityService.openAccessibilitySettings(this)
                return@setOnClickListener
            }
            val nextState = !repo.isAssistantActive()
            repo.saveAssistantActive(nextState)
            WhatsAppTranslatorAccessibilityService.syncActiveState(nextState)
            refreshAccessibilityStatus()
        }

        btnEnableAccess.setOnClickListener {
            WhatsAppTranslatorAccessibilityService.openAccessibilitySettings(this)
        }

        btnOpenWhatsApp.setOnClickListener {
            openInstalledChatApp()
        }

        btnOtaAction.setOnClickListener {
            val ready = pendingRelease
            if (ready != null) {
                if (!GitHubUpdateChecker.canInstallPackages(this)) {
                    waitingInstallPermission = true
                    txtOtaStatus.text = "Kurulum için 'Bilinmeyen uygulamalara izin ver' açılmalı."
                    GitHubUpdateChecker.openInstallUnknownAppsSettings(this)
                } else {
                    downloadAndInstallUpdate(ready)
                }
            } else {
                checkRemoteUpdate(manual = true)
            }
        }

        btnSaveSettings.setOnClickListener {
            val s = collectForm()
            if (!s.hasApiKey()) {
                showStatus("Lütfen geçerli bir API anahtarı girin.", isError = true)
                return@setOnClickListener
            }

            if (s.needsWebsiteSync()) {
                syncWebsiteAndSave(s)
            } else {
                repo.save(s)
                showStatus("Ayarlar kaydedildi. Seçili sohbet uygulamalarında anında aktif olacaktır.", isError = false)
            }
        }

        btnTestApi.setOnClickListener {
            val s = collectForm()
            if (!s.hasApiKey()) {
                showStatus("Test etmek için önce geçerli bir API anahtarı girin.", isError = true)
                showTestDialog(
                    title = "API Anahtarı Eksik",
                    message = "Test etmek için önce geçerli bir API anahtarı girin.",
                    isError = true
                )
                return@setOnClickListener
            }
            btnTestApi.isEnabled = false
            btnTestApi.text = "Test..."
            showTestLoadingDialog(s)
            val startedAt = System.currentTimeMillis()
            executor.execute {
                val res = runCatching {
                    LlmApiEngine().testConnection(s)
                }
                mainHandler.post {
                    btnTestApi.isEnabled = true
                    btnTestApi.text = "Test Et"
                    if (isFinishing || isDestroyed) return@post
                    val elapsedSec = String.format(Locale.US, "%.1f sn", (System.currentTimeMillis() - startedAt) / 1000.0)
                    res.onSuccess { out ->
                        showStatus("API bağlantısı başarılı (${out.engineUsed} • $elapsedSec).", isError = false)
                        showTestDialog(
                            title = "API Testi Başarılı",
                            message = "Motor: ${out.engineUsed}\nSüre: $elapsedSec\n\nÖrnek Çeviri:\n${out.turkishTranslation}\n\nÖrnek Yanıt:\n${out.replyInCustomerLanguage}",
                            isError = false
                        )
                    }.onFailure { err ->
                        val detail = err.message?.trim().orEmpty().ifEmpty { err.javaClass.simpleName }
                        showStatus("Bağlantı hatası: $detail", isError = true)
                        showTestDialog(
                            title = "API Testi Başarısız",
                            message = "Sağlayıcı: ${s.provider.label}\nModel: ${s.model}\nSüre: $elapsedSec\n\nHata:\n$detail",
                            isError = true
                        )
                    }
                }
            }
        }
    }

    private fun ensureBackgroundWebsiteSync(settings: AppSettings) {
        if (!settings.needsWebsiteSync()) return
        executor.execute {
            runCatching { WebsiteKnowledgeFetcher.fetchAndExtract(settings.websiteUrl) }
                .onSuccess { extracted ->
                    val now = System.currentTimeMillis()
                    cachedWebsiteKnowledge = extracted
                    cachedWebsiteUpdatedAt = now
                    val latest = repo.load().copy(
                        websiteKnowledge = extracted,
                        websiteUpdatedAt = now
                    )
                    repo.save(latest)
                    mainHandler.post {
                        txtWebsiteStatus.visibility = View.VISIBLE
                        txtWebsiteStatus.setTextColor(Color.parseColor("#69416F"))
                        txtWebsiteStatus.text = "Web sitesi kalıcı hafızada hazır (${extracted.length} karakter)."
                    }
                }
        }
    }

    private fun syncWebsiteAndSave(settings: AppSettings) {
        btnSaveSettings.isEnabled = false
        btnSaveSettings.text = "Ayarlar Kaydediliyor..."

        executor.execute {
            val res = runCatching { WebsiteKnowledgeFetcher.fetchAndExtract(settings.websiteUrl) }
            mainHandler.post {
                btnSaveSettings.isEnabled = true
                btnSaveSettings.text = "Ayarları Kaydet"
                res.onSuccess { extracted ->
                    val now = System.currentTimeMillis()
                    cachedWebsiteKnowledge = extracted
                    cachedWebsiteUpdatedAt = now

                    val updated = settings.copy(
                        websiteKnowledge = extracted,
                        websiteUpdatedAt = now
                    )
                    repo.save(updated)
                    txtWebsiteStatus.visibility = View.VISIBLE
                    txtWebsiteStatus.setTextColor(Color.parseColor("#69416F"))
                    txtWebsiteStatus.text = "Web sitesi kalıcı hafızada hazır (${extracted.length} karakter)."
                    showStatus("Ayarlar ve web sitesi bilgileri kalıcı olarak kaydedildi.", isError = false)
                }.onFailure {
                    repo.save(settings)
                    showStatus("Ayarlar kaydedildi.", isError = false)
                }
            }
        }
    }

    private fun refreshAccessibilityStatus() {
        val permEnabled = WhatsAppTranslatorAccessibilityService.isEnabled(this)
        val isActive = repo.isAssistantActive()
        btnEnableAccess.text = "Ayarlar"

        if (!permEnabled) {
            txtServiceStatusTitle.text = "Erişilebilirlik İzni Gerekli"
            txtServiceStatusTitle.setTextColor(Color.parseColor("#1A1A1A"))
            txtServiceStatusDesc.text = "Önce Ayarlar'dan Erişilebilirlik iznini açın; ardından yalnızca ihtiyacınız olduğunda Çeviriyi Başlat'a basın."
            btnEnableAccess.setBackgroundResource(R.drawable.bg_btn_primary)
            btnEnableAccess.setTextColor(Color.WHITE)
            btnToggleActive.setBackgroundResource(R.drawable.bg_btn_purple)
            btnToggleActive.setTextColor(Color.WHITE)
            btnToggleActive.text = "İzni Aç ve Başlat"
        } else if (isActive) {
            txtServiceStatusTitle.text = "Asistan Aktif — Sohbetlerde Çalışıyor"
            txtServiceStatusTitle.setTextColor(Color.parseColor("#69416F"))
            txtServiceStatusDesc.text = "Seçili sohbet uygulamalarında çeviri açık. İşiniz bitince Çeviriyi Durdur'a basıp tamamen kapatabilirsiniz."
            btnEnableAccess.setBackgroundResource(R.drawable.bg_btn_secondary)
            btnEnableAccess.setTextColor(Color.parseColor("#1A1A1A"))
            btnToggleActive.setBackgroundResource(R.drawable.bg_btn_primary)
            btnToggleActive.setTextColor(Color.WHITE)
            btnToggleActive.text = "Çeviriyi Durdur"
        } else {
            txtServiceStatusTitle.text = "Asistan Beklemede (Kapalı)"
            txtServiceStatusTitle.setTextColor(Color.parseColor("#1A1A1A"))
            txtServiceStatusDesc.text = "Kapalıyken sohbet uygulamalarında simge görünmez ve çalışmaz. Sadece ihtiyacınız olduğunda başlatın."
            btnEnableAccess.setBackgroundResource(R.drawable.bg_btn_secondary)
            btnEnableAccess.setTextColor(Color.parseColor("#1A1A1A"))
            btnToggleActive.setBackgroundResource(R.drawable.bg_btn_purple)
            btnToggleActive.setTextColor(Color.WHITE)
            btnToggleActive.text = "Çeviriyi Başlat"
        }
    }

    private fun showStatus(message: String, isError: Boolean) {
        txtFormStatus.visibility = View.VISIBLE
        txtFormStatus.text = message
        txtFormStatus.setTextColor(Color.parseColor(if (isError) "#B42318" else "#1A1A1A"))
    }

    private fun showTestLoadingDialog(settings: AppSettings) {
        activeTestDialog?.dismiss()
        activeTestDialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle("API Test Ediliyor")
            .setMessage("Sağlayıcı: ${settings.provider.label}\nModel: ${settings.model}\n\nSunucuya bağlanılıyor, lütfen bekleyin...")
            .setCancelable(false)
            .create()
        activeTestDialog?.show()
    }

    private fun showTestDialog(title: String, message: String, isError: Boolean) {
        activeTestDialog?.dismiss()
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle(title)
            .setMessage(message)
            .setCancelable(true)
            .setPositiveButton("Tamam") { d, _ -> d.dismiss() }
            .create()
        activeTestDialog = dialog
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(
            Color.parseColor(if (isError) "#B42318" else "#69416F")
        )
    }

    private fun checkRemoteUpdate(manual: Boolean) {
        btnOtaAction.isEnabled = false
        if (manual) txtOtaStatus.text = "OTA sunucusu kontrol ediliyor..."

        executor.execute {
            val res = runCatching {
                GitHubUpdateChecker.checkForUpdate(currentVersionName, currentVersionCode)
            }
            mainHandler.post {
                btnOtaAction.isEnabled = true
                res.onSuccess { remote ->
                    if (remote != null) {
                        pendingRelease = remote
                        txtOtaStatus.setTextColor(Color.parseColor("#69416F"))
                        txtOtaStatus.text = "Yeni sürüm hazır: v${remote.versionName}"
                        btnOtaAction.text = "Güncelle"
                        btnOtaAction.setBackgroundResource(R.drawable.bg_btn_primary)
                        btnOtaAction.setTextColor(Color.WHITE)
                    } else {
                        pendingRelease = null
                        txtOtaStatus.setTextColor(Color.parseColor("#1A1A1A"))
                        txtOtaStatus.text = "Sürüm güncel (v$currentVersionName)."
                        btnOtaAction.text = "Güncelle"
                        btnOtaAction.setBackgroundResource(R.drawable.bg_btn_secondary)
                        btnOtaAction.setTextColor(Color.parseColor("#69416F"))
                    }
                }.onFailure {
                    txtOtaStatus.setTextColor(Color.parseColor("#1A1A1A"))
                    txtOtaStatus.text = "Sürüm v$currentVersionName (OTA bağlantısı bekleniyor)."
                    btnOtaAction.text = "Güncelle"
                }
            }
        }
    }

    private fun downloadAndInstallUpdate(release: RemoteReleaseInfo) {
        btnOtaAction.isEnabled = false
        btnOtaAction.text = "İndiriliyor..."
        txtOtaStatus.setTextColor(Color.parseColor("#69416F"))
        txtOtaStatus.text = "v${release.versionName} indiriliyor..."

        executor.execute {
            val res = runCatching {
                GitHubUpdateChecker.downloadApk(this, release.downloadUrl)
            }
            mainHandler.post {
                btnOtaAction.isEnabled = true
                btnOtaAction.text = "Güncelle"
                res.onSuccess { apkFile ->
                    txtOtaStatus.text = "İndirme tamamlandı, kurulum açılıyor..."
                    GitHubUpdateChecker.launchApkInstaller(this, apkFile)
                }.onFailure { err ->
                    txtOtaStatus.setTextColor(Color.parseColor("#B42318"))
                    txtOtaStatus.text = "İndirme hatası: ${err.message}"
                }
            }
        }
    }
}
