package cn.luas.cgyy.ui

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.luas.cgyy.data.Repo
import cn.luas.cgyy.data.UserSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LoginScreen(prefs: SharedPreferences, onLoggedIn: (UserSession) -> Unit) {
    var account by rememberSaveable { mutableStateOf(prefs.getString("account", "").orEmpty()) }
    var password by rememberSaveable { mutableStateOf(prefs.getString("password", "").orEmpty()) }
    var remember by rememberSaveable { mutableStateOf(prefs.getBoolean("remember", true)) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun submit() {
        if (loading) return
        val acc = account.trim()
        if (acc.isEmpty() || password.isEmpty()) {
            error = "请填写账号和密码"
            return
        }
        loading = true
        error = null
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { Repo.login(acc, password) } }
                .onSuccess { session ->
                    if (remember) {
                        prefs.edit()
                            .putString("account", acc)
                            .putString("password", password)
                            .putBoolean("remember", true)
                            .apply()
                    } else {
                        prefs.edit().putString("account", acc).remove("password")
                            .putBoolean("remember", false).apply()
                    }
                    loading = false
                    onLoggedIn(session)
                }
                .onFailure { e ->
                    loading = false
                    error = e.message ?: "登录失败，请检查账号密码"
                }
        }
    }

    Surface(color = Surface, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 24.dp),
        ) {
            Spacer(Modifier.height(72.dp))

            Surface(
                color = AccentSoft,
                shape = RoundedCornerShape(18.dp),
            ) {
                Text(
                    "文",
                    color = Accent,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
            Spacer(Modifier.height(22.dp))
            Text(
                "兰文理资源预约",
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = Ink,
                letterSpacing = (-0.4).sp,
            )
            Spacer(Modifier.height(36.dp))

            OutlinedTextField(
                value = account,
                onValueChange = { account = it; error = null },
                label = { Text("学号 / 工号") },
                leadingIcon = { Icon(Icons.Default.Person, contentDescription = null, tint = Muted) },
                singleLine = true,
                enabled = !loading,
                shape = RoundedCornerShape(12.dp),
                colors = fieldColors(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it; error = null },
                label = { Text("密码") },
                leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, tint = Muted) },
                singleLine = true,
                enabled = !loading,
                shape = RoundedCornerShape(12.dp),
                colors = fieldColors(),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Checkbox(
                    checked = remember,
                    onCheckedChange = { remember = it },
                    colors = CheckboxDefaults.colors(checkedColor = Accent, uncheckedColor = Muted),
                )
                Text("记住账号密码", fontSize = 13.sp, color = InkSecondary)
            }

            if (error != null) {
                Text(
                    error!!,
                    color = Danger,
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }

            Button(
                onClick = { submit() },
                enabled = !loading,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ink, contentColor = Color.White),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.size(10.dp))
                    Text("正在登录…", fontSize = 15.sp)
                } else {
                    Text("登录", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(28.dp))
            Text(
                "非官方客户端 · 与兰州文理学院官方无关",
                fontSize = 11.sp,
                color = InkTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Accent,
    unfocusedBorderColor = Hairline,
    focusedLabelColor = Accent,
    unfocusedLabelColor = InkTertiary,
    cursorColor = Accent,
    focusedContainerColor = Surface,
    unfocusedContainerColor = Surface,
)
