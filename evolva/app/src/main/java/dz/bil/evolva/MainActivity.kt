package dz.bil.evolva

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val input = EditText(this).apply { hint = "واش نديرلك؟" }
        val send = Button(this).apply { text = "نفذ" }
        val output = TextView(this).apply { textSize = 17f }
        send.setOnClickListener {
            val command = input.text.toString().trim()
            if (command.isNotEmpty()) output.text = render(JSONObject(Core.handle(command)))
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setPadding(32, 32, 32, 32)
            addView(input)
            addView(send)
            addView(ScrollView(this@MainActivity).apply { addView(output) })
        }
        setContentView(column)
    }

    private fun render(plan: JSONObject): String = buildString {
        val steps = plan.getJSONArray("steps")
        for (i in 0 until steps.length()) {
            val step = steps.getJSONObject(i)
            val done = step.getString("status") == "done"
            appendLine((if (done) "[✓] " else "[ ] مازال ما تبناش: ") + step.getString("label"))
        }
        if (!plan.isNull("repo")) appendLine("\nالمستودع: " + plan.getString("repo"))
    }
}
