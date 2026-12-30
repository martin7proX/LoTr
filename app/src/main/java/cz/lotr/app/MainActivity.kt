package cz.lotr.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.*
import android.text.InputType
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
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

        val btnSave = Button(this).apply {
            text = "Uložit, povolit GPS a spustit"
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
                    .apply()
                requestPermsAndStart()
            }
        }

        val info = TextView(this).apply {
            text = "\nPo kliknutí povolte polohu (Vždy povolit) a v nastavení Androidu vypněte optimalizaci baterie pro tuto aplikaci."
            textSize = 13f
        }

        layout.addView(lblUrl)
        layout.addView(inputUrl)
        layout.addView(lblUa)
        layout.addView(inputUa)
        layout.addView(btnSave)
        layout.addView(info)
        setContentView(layout)

        if (prefs.getString("server_url", "")!!.isNotEmpty() &&
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            startForegroundService(Intent(this, LocationService::class.java))
        }
    }

    private fun requestPermsAndStart() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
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

    private val tick = object : Runnable {
        override fun run() {
            checkGps()
            handler.postDelayed(this, 60_000L)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(tag, "LocationService spuštěna")
        val channelId = "sys_loc"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(channelId, "Synchronizace", NotificationManager.IMPORTANCE_MIN))
        val notif = Notification.Builder(this, channelId)
            .setContentTitle("Synchronizace aktivní")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .build()
        startForeground(1, notif)

        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun checkGps() {
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            Log.w(tag, "GPS provider je v systému vypnutý")
            return
        }

        Log.d(tag, "Žádám o GPS polohu...")
        try {
            lm.requestSingleUpdate(LocationManager.GPS_PROVIDER, { loc ->
                processLocation(loc)
            }, Looper.getMainLooper())
        } catch (e: Exception) {
            Log.e(tag, "Chyba requestSingleUpdate: ${e.message}")
        }
    }

    private fun processLocation(loc: Location) {
        Log.d(tag, String.format(Locale.US, "GPS fix: %.5f, %.5f (přesnost %.1f m)", loc.latitude, loc.longitude, loc.accuracy))
        if (loc.accuracy > 50f) {
            Log.d(tag, "Bod zahozen - nepřesnost > 50 m")
            return
        }

        val prevQ = lastQueuedLoc
        val distQ = prevQ?.distanceTo(loc) ?: 999f
        if (prevQ == null || distQ >= 20f) {
            val ts = System.currentTimeMillis() / 1000L
            queue.add(String.format(Locale.US, "%.5f,%.5f,%d", loc.latitude, loc.longitude, ts))
            lastQueuedLoc = loc
            Log.d(tag, "Přidáno do fronty (posun %.1f m, ve frontě %d bodů)".format(Locale.US, distQ, queue.size))
        } else {
            Log.d(tag, "Nepřidáno - posun jen %.1f m (< 20 m)".format(Locale.US, distQ))
        }

        val prevS = lastSentLoc
        val distS = prevS?.distanceTo(loc) ?: 999f
        if (queue.isNotEmpty() && (prevS == null || distS >= 200f)) {
            val batch = queue.toList()
            Log.d(tag, "Odesílám dávku %d bodů (posun od posledního odeslání %.1f m)...".format(Locale.US, batch.size, distS))
            Thread {
                if (sendBatch(batch)) {
                    handler.post {
                        queue.removeAll(batch)
                        lastSentLoc = loc
                    }
                }
            }.start()
        }
    }

    private fun sendBatch(batch: List<String>): Boolean {
        val prefs = getSharedPreferences("lotr_prefs", Context.MODE_PRIVATE)
        val serverUrl = prefs.getString("server_url", "") ?: ""
        val userAgent = prefs.getString("user_agent", "") ?: ""
        if (serverUrl.isEmpty() || userAgent.isEmpty()) {
            Log.w(tag, "Chybí server_url nebo user_agent v nastavení")
            return false
        }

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
            Log.d(tag, "Odesláno na $fullUrl | UA=$userAgent | Odpověď serveru: HTTP $code")
            code == 204
        } catch (e: Exception) {
            Log.e(tag, "Chyba při odesílání HTTP: ${e.message}")
            false
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
