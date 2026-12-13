package agent.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            setBackgroundColor(0xFF080B12.toInt())
        }

        val title = TextView(this).apply {
            text = "AUTO AGENT AI // iQOO 15R"
            textSize = 20f
            setTextColor(0xFF00FF88.toInt())
            setPadding(0, 0, 0, 28)
        }

        val btnAcc = Button(this).apply {
            text = "1. Включить службу управления экраном"
            textSize = 14f
            setOnClickListener {
                Toast.makeText(this@MainActivity, "Найди 'Auto Agent AI' и включи!", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val btnOverlay = Button(this).apply {
            text = "2. Разрешить пульт поверх окон"
            textSize = 14f
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else {
                    Toast.makeText(this@MainActivity, "Уже разрешено!", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val btnLaunch = Button(this).apply {
            text = "3. Вывести пульт AI-агента на экран"
            textSize = 15f
            setOnClickListener {
                if (!Settings.canDrawOverlays(this)) {
                    Toast.makeText(this, "Сначала нажми кнопку 2!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (AgentAccessibilityService.instance == null) {
                    Toast.makeText(this, "Сначала включи службу в кнопке 1!", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                AgentAccessibilityService.instance?.showFloatingPanel()
                moveTaskToBack(true)
            }
        }

        layout.addView(title)
        layout.addView(btnAcc)
        layout.addView(btnOverlay)
        layout.addView(btnLaunch)
        setContentView(layout)
    }
}class AgentAccessibilityService : AccessibilityService() {
    companion object {
        var instance: AgentAccessibilityService? = null
    }

    private lateinit var wm: WindowManager
    private var panelView: LinearLayout? = null
    private var statusText: TextView? = null
    private var promptInput: EditText? = null
    private val handler = Handler(Looper.getMainLooper())
    private var isRunning = false
    private val stepHistory = mutableListOf<String>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() { isRunning = false }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        instance = null
        panelView?.let { try { wm.removeView(it) } catch (e: Exception) {} }
    }

    fun showFloatingPanel() {
        if (panelView != null) return
        val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.86).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            flag,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 90
        }

        val bg = GradientDrawable().apply {
            setColor(0xE60B0F1A.toInt())
            cornerRadius = 28f
            setStroke(3, 0xFF00FF88.toInt())
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding(24, 18, 24, 18)
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val dragTitle = TextView(this).apply {
            text = "☰ AI AGENT (перетащи)"
            textSize = 12f
            setTextColor(0xFF00FF88.toInt())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        var minimized = false
        val bodyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val btnMin = Button(this).apply {
            text = "—"
            textSize = 11f
            setOnClickListener {
                minimized = !minimized
                bodyBox.visibility = if (minimized) View.GONE else View.VISIBLE
                text = if (minimized) "+" else "—"
            }
        }

        headerRow.addView(dragTitle)
        headerRow.addView(btnMin)

        var ix = 0; var iy = 0; var tx = 0f; var ty = 0f
        headerRow.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { ix = params.x; iy = params.y; tx = e.rawX; ty = e.rawY; true }
                MotionEvent.ACTION_MOVE -> {
                    params.x = ix + (e.rawX - tx).toInt()
                    params.y = iy + (e.rawY - ty).toInt()
                    wm.updateViewLayout(container, params)
                    true
                }
                else -> false
            }
        }

        val edit = EditText(this).apply {
            hint = "Задача (напр: Включи Bluetooth / Открой настройки)"
            setHintTextColor(0xFF778899.toInt())
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        promptInput = edit

        val st = TextView(this).apply {
            text = "Статус: Готов к работе"
            textSize = 11f
            setTextColor(0xFF00F0FF.toInt())
            setPadding(0, 6, 0, 8)
        }
        statusText = st

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnRun = Button(this).apply {
            text = "▶ Пуск"
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val goal = edit.text.toString().trim()
                if (goal.isEmpty()) {
                    Toast.makeText(this@AgentAccessibilityService, "Впиши задачу!", Toast.LENGTH_SHORT).show()
                } else if (!isRunning) {
                    isRunning = true
                    stepHistory.clear()
                    st.text = "Статус: Анализирую экран..."
                    runAgentStep()
                }
            }
        }

        val btnStop = Button(this).apply {
            text = "⏹ Стоп"
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                isRunning = false
                st.text = "Статус: Остановлено"
            }
        }

        val btnClose = Button(this).apply {
            text = "✕"
            textSize = 12f
            setOnClickListener {
                isRunning = false
                wm.removeView(container)
                panelView = null
            }
        }

        btnRow.addView(btnRun)
        btnRow.addView(btnStop)
        btnRow.addView(btnClose)

        bodyBox.addView(edit)
        bodyBox.addView(st)
        bodyBox.addView(btnRow)

        container.addView(headerRow)
        container.addView(bodyBox)
        wm.addView(container, params)
        panelView = container
    }

    private fun collectScreenNodes(): String {
        val root = rootInActiveWindow ?: return "[]"
        val arr = JSONArray()
        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null) return
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val txt = (node.text?.toString() ?: "").trim()
            val desc = (node.contentDescription?.toString() ?: "").trim()
            if ((txt.isNotEmpty() || desc.isNotEmpty() || node.isClickable) && rect.width() > 8 && rect.height() > 8) {
                if (arr.length() < 55) {
                    val obj = JSONObject()
                    if (txt.isNotEmpty()) obj.put("t", txt.take(40))
                    if (desc.isNotEmpty()) obj.put("d", desc.take(40))
                    obj.put("c", node.isClickable)
                    obj.put("x", rect.centerX())
                    obj.put("y", rect.centerY())
                    arr.put(obj)
                }
            }
            for (i in 0 until node.childCount) traverse(node.getChild(i))
        }
        traverse(root)
        return arr.toString()
    }

    private fun showTapMarker(x: Int, y: Int, label: String) {
        handler.post {
            try {
                val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }
                val marker = TextView(this).apply {
                    text = "◎ $label"
                    textSize = 11f
                    setTextColor(0xFF00FF88.toInt())
                    setBackgroundColor(0xAA000000.toInt())
                    setPadding(12, 6, 12, 6)
                }
                val p = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    flag,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    this.x = (x - 40).coerceAtLeast(10)
                    this.y = (y - 30).coerceAtLeast(40)
                }
                wm.addView(marker, p)
                handler.postDelayed({ try { wm.removeView(marker) } catch (e: Exception) {} }, 1200)
            } catch (e: Exception) {}
        }
    }

    private fun performTap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 60)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun performSwipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 260)
        dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun runAgentStep() {
        if (!isRunning) return
        val goal = promptInput?.text?.toString()?.trim() ?: return
        val dm = resources.displayMetrics
        val screenJson = collectScreenNodes()

        Thread {
            try {
                val apiUrl = String(Base64.decode("aHR0cHM6Ly9nZW4ucG9sbGluYXRpb25zLmFpL3YxL2NoYXQvY29tcGxldGlvbnM=", Base64.DEFAULT))
                val key = "sk_qwKV6FlQMuxpw187l4w9dZsXyCjCezyA"
                val sysPrompt = "Ты автономный Android UI-агент. Экран: ${dm.widthPixels}x${dm.heightPixels}. " +
                    "Цель пользователя: '$goal'. Прошлые шаги: ${stepHistory.takeLast(4)}. " +
                    "Элементы экрана (t=текст, d=описание, x,y=центр): $screenJson. " +
                    "Верни ТОЛЬКО валидный JSON без markdown: " +
                    "{\"action\":\"tap\"|\"swipe\"|\"back\"|\"done\",\"x\":число,\"y\":число,\"x2\":число,\"y2\":число,\"reason\":\"кратко по-русски\"}."

                val body = JSONObject().apply {
                                        put("model", "openai-fast")
                    put("reasoning_effort", "none")
                    put("max_tokens", 160)
                    put("messages", JSONArray().apply {
                        put(JSONObject().apply { put("role", "system"); put("content", sysPrompt) })
                        put(JSONObject().apply { put("role", "user"); put("content", "Выполни следующий шаг.") })
                    })
                }

                val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Authorization", "Bearer $key")
                    setRequestProperty("Content-Type", "application/json")
                    doOutput = true
                    connectTimeout = 12000
                    readTimeout = 12000
                }
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
                val respStr = conn.inputStream.bufferedReader().readText()
                val content = JSONObject(respStr).getJSONArray("choices").getJSONObject(0)
                    .getJSONObject("message").getString("content")
                    .replace("```json", "").replace("```", "").trim()

                val cmd = JSONObject(content)
                val action = cmd.optString("action", "done")
                val reason = cmd.optString("reason", action)
                stepHistory.add("$action: $reason")

                handler.post {
                    statusText?.text = "AI: $reason"
                    when (action) {
                        "tap" -> {
                            val x = cmd.optInt("x", 500)
                            val y = cmd.optInt("y", 500)
                            showTapMarker(x, y, reason)
                            performTap(x.toFloat(), y.toFloat())
                        }
                        "swipe" -> {
                            val x1 = cmd.optInt("x", 500)
                            val y1 = cmd.optInt("y", 1400)
                            val x2 = cmd.optInt("x2", 500)
                            val y2 = cmd.optInt("y2", 500)
                            showTapMarker(x1, y1, reason)
                            performSwipe(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat())
                        }
                        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
                        "done" -> {
                            isRunning = false
                            statusText?.text = "Готово: $reason"
                        }
                    }
                    if (isRunning) handler.postDelayed({ runAgentStep() }, 2400)
                }
            } catch (e: Exception) {
                handler.post {
                    statusText?.text = "Повтор анализа..."
                    if (isRunning) handler.postDelayed({ runAgentStep() }, 3000)
                }
            }
        }.start()
    }
}
