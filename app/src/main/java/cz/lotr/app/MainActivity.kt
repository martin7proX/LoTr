package cz.lotr.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.os.*
import android.telephony.*
import android.text.InputType
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("lotr_prefs", Context.MODE_PRIVATE)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }

        val lblUrl = TextView(this).apply { text = "Doména (včetně https://):" }
        val inputUrl = EditText(this).apply {
            hint = "https://" + "vasedomena.cz"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(prefs.getString("server_url", ""))
        }

        val lblUa = TextView(this).apply {
            text = "User-Agent (např. LoTr1):"
            setPadding(0, 24, 0, 0)
        }
        val inputUa = EditText(this).apply {
            hint = "LoTr1"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(prefs.getString("user_agent", ""))
        }

        fun numField(label: String, key: String, def: String): Pair<TextView, EditText> {
            val lbl = TextView(this).apply {
                text = label
                setPadding(0, 24, 0, 0)
            }
            val et = EditText(this).apply {
                hint = def
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(prefs.getString(key, def))
            }
            return lbl to et
        }

        val (lblTimeout, inputTimeout) = numField("Timeout GPS fixu (s):", "gps_timeout_s", "30")
        val (lblAcc, inputAcc) = numField("Max. přesnost GPS (m):", "accuracy_max_m", "65")
        val (lblQueue, inputQueue) = numField("Min. posun pro zařazení do fronty (m):", "queue_min_dist_m", "20")
        val (lblSend, inputSend) = numField("Min. posun pro odeslání dávky (m):", "send_min_dist_m", "200")
        val (lblIdle, inputIdle) = numField("Timeout při stání (min):", "idle_flush_min", "20")
        val (lblAlarm, inputAlarm) = numField("Interval budíku (s):", "alarm_interval_s", "60")
        val (lblAgps, inputAgps) = numField("Interval A-GPS (dny):", "agps_interval_d", "5")

        val btnSave = Button(this).apply {
            text = "Uložit, povolit GPS/BTS a spustit"
            setOnClickListener {
                val url = inputUrl.text.toString().trim().trimEnd('/')
                val ua = inputUa.text.toString().trim()
                if (url.isEmpty() || ua.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Vyplňte obě pole", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                prefs.edit()
                    .putString("server_url", url)
                    .putString("user_agent", ua)
                    .putString("gps_timeout_s", inputTimeout.text.toString().trim().ifEmpty { "30" })
                    .putString("accuracy_max_m", inputAcc.text.toString().trim().ifEmpty { "65" })
                    .putString("queue_min_dist_m", inputQueue.text.toString().trim().ifEmpty { "20" })
                    .putString("send_min_dist_m", inputSend.text.toString().trim().ifEmpty { "200" })
                    .putString("idle_flush_min", inputIdle.text.toString().trim().ifEmpty { "20" })
                    .putString("alarm_interval_s", inputAlarm.text.toString().trim().ifEmpty { "60" })
                    .putString("agps_interval_d", inputAgps.text.toString().trim().ifEmpty { "5" })
                    .apply()
                requestPermsAndStart()
            }
        }

        val btnLogs = Button(this).apply {
            text = "Zobrazit logy"
            setOnClickListener {
                startActivity(Intent(this@MainActivity, LogActivity::class.java))
            }
        }

        val info = TextView(this).apply {
            text = "\nPo kliknutí povolte polohu (Vždy povolit), telefonní stav (pro BTS) a vypněte optimalizaci baterie."
            textSize = 13f
        }

        layout.addView(lblUrl)
        layout.addView(inputUrl)
        layout.addView(lblUa)
        layout.addView(inputUa)
        layout.addView(lblTimeout)
        layout.addView(inputTimeout)
        layout.addView(lblAcc)
        layout.addView(inputAcc)
        layout.addView(lblQueue)
        layout.addView(inputQueue)
        layout.addView(lblSend)
        layout.addView(inputSend)
        layout.addView(lblIdle)
        layout.addView(inputIdle)
        layout.addView(lblAlarm)
        layout.addView(inputAlarm)
        layout.addView(lblAgps)
        layout.addView(inputAgps)
        layout.addView(btnSave)
        layout.addView(btnLogs)
        layout.addView(info)

        val scroll = ScrollView(this)
        scroll.addView(layout)
        setContentView(scroll)

        if (prefs.getString("server_url", "")!!.isNotEmpty() &&
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            startForegroundService(Intent(this, LocationService::class.java))
        }
    }

    private fun requestPermsAndStart() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= 33) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        requestPermissions(perms.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (Build.VERSION.SDK_INT >= 29 &&
            checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
        }
        startForegroundService(Intent(this, LocationService::class.java))
        Toast.makeText(this, "Uloženo a spuštěno", Toast.LENGTH_SHORT).show()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val prefs = context.getSharedPreferences("lotr_prefs", Context.MODE_PRIVATE)
            if (!prefs.getString("server_url", "").isNullOrEmpty()) {
                context.startForegroundService(Intent(context, LocationService::class.java))
            }
        }
    }
}


class LocationService : Service() {
    private val tag = "LoTr"
    private val handler = Handler(Looper.getMainLooper())
    private val queue = mutableListOf<String>()
    private var lastQueuedLoc: Location? = null
    private var lastSentLoc: Location? = null
    private var lastSentTimeMs: Long = 0L
    private var lastSentCell: String? = null
    private var gotGoodGpsThisCycle = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var gpsListener: LocationListener? = null
    private var timeoutRunnable: Runnable? = null
    private var isChecking = false

    private fun prefInt(key: String, def: Int): Int {
        val prefs = getSharedPreferences("lotr_prefs", Context.MODE_PRIVATE)
        return prefs.getString(key, null)?.toIntOrNull() ?: def
    }

    private fun prefFloat(key: String, def: Float): Float {
        val prefs = getSharedPreferences("lotr_prefs", Context.MODE_PRIVATE)
        return prefs.getString(key, null)?.toFloatOrNull() ?: def
    }

    override fun onCreate() {
        super.onCreate()
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LoTr::GpsWakeLock")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channelId = "sys_loc"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(channelId, "Synchronizace", NotificationManager.IMPORTANCE_MIN))
        val notif = Notification.Builder(this, channelId)
            .setContentTitle("Synchronizace aktivní")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .build()
        startForeground(1, notif)

        scheduleNextAlarm()
        checkLocationOrBts()
        return START_STICKY
    }

    private fun scheduleNextAlarm() {
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(this, LocationService::class.java)
        val pi = PendingIntent.getForegroundService(
            this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val intervalMs = prefInt("alarm_interval_s", 60) * 1000L
        val triggerAt = SystemClock.elapsedRealtime() + intervalMs
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
        } catch (_: Exception) {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
        }
    }

    @SuppressLint("MissingPermission")
    private fun checkLocationOrBts() {
        if (isChecking) {
            Log.d(tag, "checkLocationOrBts už běží -> přeskakuji")
            return
        }
        isChecking = true

        val timeoutS = prefInt("gps_timeout_s", 30)
        wakeLock?.acquire(timeoutS * 1000L + 10_000L)
        maybeUpdateAgpsOnWifi()

        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        gotGoodGpsThisCycle = false

        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            Log.d(tag, "GPS vypnutá -> zkouším BTS")
            handleBtsFallback()
            isChecking = false
            return
        }

        val accMax = prefFloat("accuracy_max_m", 65f)

        Log.d(tag, "Žádám o GPS polohu (timeout ${timeoutS}s)...")

        gpsListener?.let { lm.removeUpdates(it) }

        val listener = object : LocationListener {
            override fun onLocationChanged(loc: Location) {
                Log.d(tag, "onLocationChanged: provider=${loc.provider} accuracy=${loc.accuracy}")
                if (loc.accuracy <= accMax) {
                    lm.removeUpdates(this)
                    val tr = timeoutRunnable
                    if (tr != null) handler.removeCallbacks(tr)
                    if (!gotGoodGpsThisCycle) {
                        gotGoodGpsThisCycle = true
                        processGpsLocation(loc)
                    }
                    isChecking = false
                } else {
                    Log.d(tag, String.format(Locale.US, "Čekám na zpřesnění GPS (%.1f m > %.0f m)...", loc.accuracy, accMax))
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        gpsListener = listener

        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            val runnable = Runnable {
                if (!gotGoodGpsThisCycle) {
                    lm.removeUpdates(listener)
                    Log.d(tag, "GPS timeout ${timeoutS}s bez přesného fixu -> zkouším BTS")
                    handleBtsFallback()
                }
                isChecking = false
            }
            timeoutRunnable = runnable
            handler.postDelayed(runnable, timeoutS * 1000L)
        } catch (e: Exception) {
            Log.e(tag, "Chyba GPS: ${e.message}")
            handleBtsFallback()
            isChecking = false
        }
    }

    private fun processGpsLocation(loc: Location) {
        Log.d(tag, String.format(Locale.US, "GPS fix: %.5f, %.5f (přesnost %.1f m)", loc.latitude, loc.longitude, loc.accuracy))
        lastSentCell = null

        val nowMs = System.currentTimeMillis()
        val minQueueDist = prefFloat("queue_min_dist_m", 20f)
        val minSendDist = prefFloat("send_min_dist_m", 200f)
        val idleFlushMs = prefInt("idle_flush_min", 20) * 60_000L

        val prevQ = lastQueuedLoc
        val distQ = prevQ?.distanceTo(loc) ?: 999f
        if (prevQ == null || distQ >= minQueueDist) {
            val ts = nowMs / 1000L
            queue.add(String.format(Locale.US, "%.5f,%.5f,%d", loc.latitude, loc.longitude, ts))
            lastQueuedLoc = loc
            Log.d(tag, "GPS přidáno do fronty (posun %.1f m, ve frontě %d bodů)".format(Locale.US, distQ, queue.size))
        }

        val prevS = lastSentLoc
        val distS = prevS?.distanceTo(loc) ?: 999f
        val idleTimeoutReached = (nowMs - lastSentTimeMs) >= idleFlushMs

        if (queue.isNotEmpty() && (prevS == null || distS >= minSendDist || idleTimeoutReached)) {
            val batch = queue.toList()
            Thread {
                if (sendBatch(batch) == 204) {
                    handler.post {
                        queue.removeAll(batch)
                        lastSentLoc = loc
                        lastSentTimeMs = System.currentTimeMillis()
                        Log.d(tag, "Fronta (${batch.size} GPS bodů) odeslána")
                    }
                }
            }.start()
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleBtsFallback() {
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                tm.requestCellInfoUpdate(mainExecutor, object : TelephonyManager.CellInfoCallback() {
                    override fun onCellInfo(cellInfo: MutableList<CellInfo>) {
                        processCellList(cellInfo)
                    }
                    override fun onError(errorCode: Int, detail: Throwable?) {
                        processCellList(tm.allCellInfo ?: emptyList())
                    }
                })
                return
            } catch (_: Exception) {}
        }
        processCellList(tm.allCellInfo ?: emptyList())
    }

    private fun processCellList(cells: List<CellInfo>) {
        val candidates = mutableListOf<String>()
        for (info in cells.sortedByDescending { it.isRegistered }) {
            val key = extractCellKey(info)
            if (key != null && !candidates.contains(key)) {
                candidates.add(key)
            }
        }

        Log.d(tag, "Nalezeno ${candidates.size} unikátních BTS buněk: $candidates")
        if (candidates.isEmpty()) {
            flushQueueIfNeeded()
            return
        }

        if (candidates[0] == lastSentCell) {
            Log.d(tag, "BTS nezměněna (${candidates[0]}) -> kontroluji frontu")
            flushQueueIfNeeded()
            return
        }

        val ts = System.currentTimeMillis() / 1000L
        Thread {
            for (cellKey in candidates) {
                val testBatch = queue.toMutableList().apply { add("$cellKey,$ts") }
                Log.d(tag, "Zkouším odeslat BTS $cellKey...")
                val code = sendBatch(testBatch)
                if (code == 204) {
                    handler.post {
                        queue.clear()
                        lastSentCell = candidates[0]
                        lastSentTimeMs = System.currentTimeMillis()
                        Log.d(tag, "BTS $cellKey úspěšně přeložena a uložena (HTTP 204)")
                    }
                    return@Thread
                } else if (code == 503 || code <= 0) {
                    Log.e(tag, "Chyba serveru/tokenu (HTTP $code) -> přerušuji zkoušení dalších buněk")
                    return@Thread
                } else {
                    Log.d(tag, "BTS $cellKey server nezná (HTTP $code) -> zkouším další buňku")
                }
            }
            handler.post {
                lastSentCell = candidates[0]
                Log.w(tag, "Žádnou z ${candidates.size} BTS buněk server nepřeložil -> kontroluji frontu GPS")
                flushQueueIfNeeded()
            }
        }.start()
    }

    private fun flushQueueIfNeeded() {
        if (queue.isEmpty()) return
        val idleFlushMs = prefInt("idle_flush_min", 20) * 60_000L
        val idleTimeoutReached = (System.currentTimeMillis() - lastSentTimeMs) >= idleFlushMs
        if (!idleTimeoutReached) return

        val batch = queue.toList()
        Thread {
            if (sendBatch(batch) == 204) {
                handler.post {
                    queue.removeAll(batch)
                    lastSentTimeMs = System.currentTimeMillis()
                    Log.d(tag, "Zbytková fronta (${batch.size} GPS bodů) doposlána po timeoutu stání")
                }
            }
        }.start()
    }

    @SuppressLint("MissingPermission")
    private fun maybeUpdateAgpsOnWifi() {
        val prefs = getSharedPreferences("lotr_prefs", Context.MODE_PRIVATE)
        val lastAgps = prefs.getLong("last_agps_update", 0L)
        val now = System.currentTimeMillis()
        val agpsIntervalMs = prefInt("agps_interval_d", 5) * 86_400_000L
        if (now - lastAgps < agpsIntervalMs) return

        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetworkInfo
        if (net != null && net.isConnected && net.type == ConnectivityManager.TYPE_WIFI) {
            try {
                val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
                val bundle = Bundle()
                lm.sendExtraCommand(LocationManager.GPS_PROVIDER, "force_xtra_injection", bundle)
                lm.sendExtraCommand(LocationManager.GPS_PROVIDER, "force_time_injection", bundle)
                prefs.edit().putLong("last_agps_update", now).apply()
                Log.d(tag, "A-GPS (XTRA + čas) úspěšně aktualizováno přes Wi-Fi")
            } catch (e: Exception) {
                Log.w(tag, "Chyba aktualizace A-GPS: ${e.message}")
            }
        }
    }

    private fun extractCellKey(info: CellInfo): String? {
        return when (info) {
            is CellInfoLte -> {
                val id = info.cellIdentity
                if (id.ci != CellInfo.UNAVAILABLE && id.tac != CellInfo.UNAVAILABLE) {
                    val mcc = id.mccString?.toIntOrNull() ?: 230
                    val mnc = id.mncString?.toIntOrNull() ?: 1
                    "$mcc,$mnc,${id.tac},${id.ci}"
                } else null
            }
            is CellInfoGsm -> {
                val id = info.cellIdentity
                if (id.cid != CellInfo.UNAVAILABLE && id.lac != CellInfo.UNAVAILABLE) {
                    val mcc = id.mccString?.toIntOrNull() ?: 230
                    val mnc = id.mncString?.toIntOrNull() ?: 1
                    "$mcc,$mnc,${id.lac},${id.cid}"
                } else null
            }
            is CellInfoWcdma -> {
                val id = info.cellIdentity
                if (id.cid != CellInfo.UNAVAILABLE && id.lac != CellInfo.UNAVAILABLE) {
                    val mcc = id.mccString?.toIntOrNull() ?: 230
                    val mnc = id.mncString?.toIntOrNull() ?: 1
                    "$mcc,$mnc,${id.lac},${id.cid}"
                } else null
            }
            is CellInfoNr -> {
                val id = info.cellIdentity as? CellIdentityNr ?: return null
                if (id.nci != CellInfo.UNAVAILABLE_LONG && id.tac != CellInfo.UNAVAILABLE) {
                    val mcc = id.mccString?.toIntOrNull() ?: 230
                    val mnc = id.mncString?.toIntOrNull() ?: 1
                    "$mcc,$mnc,${id.tac},${id.nci}"
                } else null
            }
            else -> null
        }
    }

    private fun sendBatch(batch: List<String>): Int {
        val prefs = getSharedPreferences("lotr_prefs", Context.MODE_PRIVATE)
        val serverUrl = prefs.getString("server_url", "") ?: ""
        val userAgent = prefs.getString("user_agent", "") ?: ""
        if (serverUrl.isEmpty() || userAgent.isEmpty()) return -1

        return try {
            val payload = batch.joinToString(";")
            val fullUrl = "$serverUrl/$payload"
            val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "")
            }
            val code = conn.responseCode
            conn.disconnect()
            Log.d(tag, "Odesláno: $fullUrl | HTTP $code")
            code
        } catch (e: Exception) {
            Log.e(tag, "Chyba HTTP: ${e.message}")
            -1
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
