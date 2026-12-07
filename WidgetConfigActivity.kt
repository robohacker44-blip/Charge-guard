package com.chargeguard

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Opens when a widget is added (and when it is reconfigured) so the user picks its readings and color. */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        enableEdgeToEdge()
        val act = this
        setContent {
            var p by remember { mutableStateOf(WidgetPrefs.get(act, id)) }
            CGTheme(Color(p.accent)) {
                Column(Modifier.fillMaxSize().background(Bg).systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    Text("Widget settings", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    SwitchRow("Temperature", p.temp) { p = p.copy(temp = it) }
                    SwitchRow("Voltage", p.volt) { p = p.copy(volt = it) }
                    SwitchRow("Current", p.cur) { p = p.copy(cur = it) }
                    SwitchRow("Charging power", p.pow) { p = p.copy(pow = it) }
                    SwitchRow("Time to full / time left", p.time) { p = p.copy(time = it) }
                    Text("Battery level and status are always shown. The charging source appears next to the status.", color = Muted, fontSize = 12.sp)
                    Text("Accent color", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
                    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf(0xFFDC143CL, 0xFFFF3B3BL, 0xFFFF6A00L, 0xFF00E5FFL, 0xFF7C4DFFL, 0xFF2ECC71L).forEach { c ->
                            Box(Modifier.size(36.dp).clip(CircleShape).background(Color(c))
                                .border(if (p.accent == c) 3.dp else 0.dp, Color.White, CircleShape)
                                .clickable { p = p.copy(accent = c) })
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = {
                        WidgetPrefs.put(act, id, p)
                        BatteryWidget.updateAll(act)
                        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                        finish()
                    }, colors = ButtonDefaults.buttonColors(containerColor = Color(p.accent)), modifier = Modifier.fillMaxWidth()) {
                        Text("Save widget")
                    }
                }
            }
        }
    }
}
