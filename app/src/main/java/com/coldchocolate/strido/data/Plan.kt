package com.coldchocolate.strido.data

import android.content.Context
import com.coldchocolate.strido.tests.PlanItem
import com.coldchocolate.strido.tests.TestKind
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** The physio's home exercise plan, kept on the phone as plan.json (numbers only). */
class PlanStore(ctx: Context) {
    private val file = File(ctx.filesDir, "plan.json")

    fun load(): List<PlanItem> {
        val saved = try {
            if (!file.exists()) emptyMap() else JSONArray(file.readText()).let { arr ->
                (0 until arr.length()).associate { i ->
                    val o = arr.getJSONObject(i)
                    val k = TestKind.valueOf(o.getString("kind"))
                    k to PlanItem(k, o.getBoolean("on"), o.getInt("sets"), o.getInt("reps"), o.getInt("target"), o.getInt("hold"))
                }
            }
        } catch (_: Exception) { emptyMap() }
        return TestKind.entries.filter { it.exercise }.map { saved[it] ?: PlanItem.default(it) }
    }

    fun save(items: List<PlanItem>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().put("kind", it.kind.name).put("on", it.on).put("sets", it.sets)
                .put("reps", it.reps).put("target", it.target).put("hold", it.holdS))
        }
        file.writeText(arr.toString())
    }
}
