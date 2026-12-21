package com.local.ssdplayer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PlaybackPrefs
    private lateinit var adapter: BrowserAdapter

    private lateinit var tvStorageInfo: TextView
    private lateinit var tvPath: TextView
    private lateinit var tvEmpty: TextView
    private lateinit var permissionBanner: LinearLayout
    private lateinit var btnGrantPermission: Button
    private lateinit var btnSwitchDrive: Button
    private lateinit var btnRefresh: Button
    private lateinit var rvEntries: RecyclerView

    private var storageRoots: List<StorageRoot> = emptyList()
    private var currentRoot: StorageRoot? = null
    private var currentDir: File? = null

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        updatePermissionBanner()
        refreshRootsAndOpen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = PlaybackPrefs(this)

        tvStorageInfo = findViewById(R.id.tvStorageInfo)
        tvPath = findViewById(R.id.tvPath)
        tvEmpty = findViewById(R.id.tvEmpty)
        permissionBanner = findViewById(R.id.permissionBanner)
        btnGrantPermission = findViewById(R.id.btnGrantPermission)
        btnSwitchDrive = findViewById(R.id.btnSwitchDrive)
        btnRefresh = findViewById(R.id.btnRefresh)
        rvEntries = findViewById(R.id.rvEntries)

        adapter = BrowserAdapter { entry -> handleEntryClick(entry) }
        rvEntries.layoutManager = LinearLayoutManager(this)
        rvEntries.adapter = adapter
        rvEntries.itemAnimator = null

        btnGrantPermission.setOnClickListener { requestStorageAccess() }
        btnSwitchDrive.setOnClickListener { showDriveSelector() }
        btnRefresh.setOnClickListener { refreshRootsAndOpen(keepCurrentDir = true) }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val root = currentRoot
                val dir = currentDir
                if (root != null && dir != null && dir.absolutePath != root.path.absolutePath) {
                    val parent = dir.parentFile
                    if (parent != null && parent.absolutePath.startsWith(root.path.absolutePath)) {
                        openDirectory(parent)
                        return
                    }
                }
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        })

        checkPermissionsOnStart()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionBanner()
        if (currentDir != null) {
            openDirectory(currentDir!!, restoreFocus = false)
        } else {
            refreshRootsAndOpen()
        }
    }

    private fun hasFullStorageAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun checkPermissionsOnStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            updatePermissionBanner()
            // Still probe storage right away (some TV ROMs allow USB reading directly)
            refreshRootsAndOpen()
        } else {
            val perms = arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            val granted = perms.all {
                ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
            }
            if (!granted) {
                requestPermissionLauncher.launch(perms)
            } else {
                refreshRootsAndOpen()
            }
        }
    }

    private fun updatePermissionBanner() {
        permissionBanner.visibility = if (hasFullStorageAccess()) View.GONE else View.VISIBLE
    }

    private fun requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val perAppIntent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:$packageName")
            }
            val generalIntent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            try {
                startActivity(perAppIntent)
            } catch (_: Exception) {
                try {
                    startActivity(generalIntent)
                } catch (_: Exception) {
                    Toast.makeText(
                        this,
                        "กล่องรุ่นนี้ไม่เปิดหน้าตั้งค่าสิทธิ์อัตโนมัติ ให้เปิดที่ การตั้งค่า > แอป > สิทธิ์พิเศษ",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        } else {
            requestPermissionLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE))
        }
    }

    private fun refreshRootsAndOpen(keepCurrentDir: Boolean = false) {
        storageRoots = StorageHelper.getStorageRoots(this)

        if (storageRoots.isEmpty()) {
            currentRoot = null
            currentDir = null
            tvStorageInfo.text = "ไม่พบไดรฟ์"
            tvPath.text = "กรุณาเสียบ External SSD / USB แล้วกดรีเฟรช"
            adapter.submitList(emptyList())
            tvEmpty.visibility = View.VISIBLE
            tvEmpty.text = "ไม่พบพื้นที่เก็บข้อมูลที่อ่านได้\nตรวจสอบสาย SSD หรือกดปุ่มอนุญาตสิทธิ์ด้านบน"
            return
        }

        val previousPath = currentDir?.absolutePath
        val selectedRoot = if (keepCurrentDir && currentRoot != null) {
            storageRoots.firstOrNull { it.path.absolutePath == currentRoot?.path?.absolutePath }
                ?: storageRoots.first()
        } else {
            val savedRoot = prefs.lastRootPath
            storageRoots.firstOrNull { it.isRemovable }
                ?: storageRoots.firstOrNull { it.path.absolutePath == savedRoot }
                ?: storageRoots.first()
        }

        currentRoot = selectedRoot
        prefs.lastRootPath = selectedRoot.path.absolutePath
        updateStorageHeader(selectedRoot)

        val targetDir = if (keepCurrentDir && previousPath != null && File(previousPath).exists()) {
            File(previousPath)
        } else {
            selectedRoot.path
        }
        openDirectory(targetDir, restoreFocus = true)
    }

    private fun updateStorageHeader(root: StorageRoot) {
        val spaceText = if (root.totalBytes > 0L) {
            "ว่าง ${StorageHelper.formatSize(root.freeBytes)} / ${StorageHelper.formatSize(root.totalBytes)}"
        } else {
            "พร้อมใช้งาน"
        }
        tvStorageInfo.text = "${root.label}  •  $spaceText"
    }

    private fun openDirectory(dir: File, restoreFocus: Boolean = true) {
        currentDir = dir
        tvPath.text = dir.absolutePath

        val isAtRoot = currentRoot?.path?.absolutePath == dir.absolutePath
        val entries = StorageHelper.listDirectory(dir, isAtRoot, prefs)
        adapter.submitList(entries)

        val hasRealContent = entries.any { !it.isParentLink }
        if (hasRealContent) {
            tvEmpty.visibility = View.GONE
        } else {
            tvEmpty.visibility = View.VISIBLE
            tvEmpty.text = if (!hasFullStorageAccess() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                "ไม่พบไฟล์วิดีโอหรือโฟลเดอร์ในตำแหน่งนี้\nหากใช้ Android 11+ กรุณากดอนุญาตสิทธิ์เข้าถึงไฟล์ด้านบน"
            } else {
                "โฟลเดอร์นี้ไม่มีโฟลเดอร์ย่อยหรือไฟล์วิดีโอที่รองรับ"
            }
        }

        if (restoreFocus && entries.isNotEmpty()) {
            rvEntries.post {
                rvEntries.layoutManager?.findViewByPosition(0)?.requestFocus()
            }
        }
    }

    private fun handleEntryClick(entry: BrowserEntry) {
        if (entry.isDirectory) {
            openDirectory(entry.file, restoreFocus = true)
            return
        }

        val progress = prefs.getProgress(entry.file)
        if (progress != null && progress.positionMs >= 10_000L) {
            val posLabel = StorageHelper.formatDuration(progress.positionMs)
            AlertDialog.Builder(this)
                .setTitle(entry.file.name)
                .setMessage("พบตำแหน่งที่ดูค้างไว้ที่ $posLabel")
                .setPositiveButton("ดูต่อ") { _, _ -> launchPlayer(entry.file, progress.positionMs) }
                .setNegativeButton("เริ่มใหม่") { _, _ ->
                    prefs.clearProgress(entry.file)
                    launchPlayer(entry.file, 0L)
                }
                .show()
        } else {
            launchPlayer(entry.file, 0L)
        }
    }

    private fun launchPlayer(videoFile: File, startPositionMs: Long) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_VIDEO_PATH, videoFile.absolutePath)
            putExtra(PlayerActivity.EXTRA_START_POSITION_MS, startPositionMs)
        }
        startActivity(intent)
    }

    private fun showDriveSelector() {
        storageRoots = StorageHelper.getStorageRoots(this)
        if (storageRoots.isEmpty()) {
            Toast.makeText(this, "ไม่พบไดรฟ์ USB / SSD", Toast.LENGTH_SHORT).show()
            return
        }
        val labels = storageRoots.map { root ->
            val kind = if (root.isRemovable) "[SSD/USB]" else "[ในเครื่อง]"
            val space = if (root.totalBytes > 0L) " - ว่าง ${StorageHelper.formatSize(root.freeBytes)}" else ""
            "$kind ${root.label}$space\n${root.path.absolutePath}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("เลือกไดรฟ์")
            .setItems(labels) { _, index ->
                val chosen = storageRoots[index]
                currentRoot = chosen
                prefs.lastRootPath = chosen.path.absolutePath
                updateStorageHeader(chosen)
                openDirectory(chosen.path, restoreFocus = true)
            }
            .setNegativeButton("ยกเลิก", null)
            .show()
    }
}
