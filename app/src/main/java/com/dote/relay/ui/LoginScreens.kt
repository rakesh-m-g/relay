package com.dote.relay.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.data.Auth
import com.dote.relay.data.Telegram
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

@Composable
fun SignIn(auth: Auth) {
    val error by Telegram.error.collectAsState()
    Column(
        Modifier
            .fillMaxSize()
            .background(Ground)
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
            // A tablet keeps the sign-in steps a phone's width, in the middle.
            .wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = 520.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.height(32.dp))
        when (auth) {
            Auth.NeedKeys -> KeysStep()
            Auth.Starting, Auth.Ready -> Waiting()
            Auth.Phone -> PhoneStep()
            is Auth.Code -> CodeStep(auth.phone)
            is Auth.Qr -> QrStep(auth.link)
            is Auth.Password -> PasswordStep(auth.hint)
            is Auth.UseOfficialApp -> {
                Heading("One more step")
                Body(auth.reason)
                Button(onClick = Telegram::useQr, modifier = Modifier.fillMaxWidth()) { Text("Show QR code") }
            }
        }
        error?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
            if (auth == Auth.Starting || auth == Auth.Phone) {
                TextButton(onClick = Telegram::resetKeys) { Text("Enter the API ID and hash again") }
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)

@Composable
private fun Body(text: String) = Text(text, fontSize = 15.sp, color = Muted, lineHeight = 21.sp)

@Composable
private fun Waiting() {
    Box(Modifier.fillMaxWidth().padding(top = 120.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun KeysStep() {
    var id by remember { mutableStateOf("") }
    var hash by remember { mutableStateOf("") }
    val parsed = id.trim().toIntOrNull()
    Heading("Connect Relay to Telegram")
    Body("Create a free app at my.telegram.org, under API development tools, then enter its API ID and hash. They stay on this phone.")
    OutlinedTextField(
        value = id,
        onValueChange = { id = it },
        label = { Text("API ID") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = hash,
        onValueChange = { hash = it },
        label = { Text("API hash") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = { parsed?.let { Telegram.saveKeys(it, hash) } },
        enabled = parsed != null && hash.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Continue") }
}

@Composable
private fun PhoneStep() {
    var phone by remember { mutableStateOf("") }
    Heading("Sign in to Telegram")
    Body("Enter your number with its country code. Telegram will send a code to your Telegram app.")
    OutlinedTextField(
        value = phone,
        onValueChange = { phone = it },
        label = { Text("Phone number") },
        placeholder = { Text("+91 98765 43210") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = { Telegram.submitPhone(phone) },
        enabled = phone.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Send code") }
    TextButton(onClick = Telegram::useQr, modifier = Modifier.fillMaxWidth()) { Text("Use a QR code instead") }
}

@Composable
private fun CodeStep(phone: String) {
    var code by remember { mutableStateOf("") }
    Heading("Enter the code")
    Body("Telegram sent it to $phone.")
    OutlinedTextField(
        value = code,
        onValueChange = { code = it },
        label = { Text("Code") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = { Telegram.submitCode(code) },
        enabled = code.isNotBlank(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Sign in") }
}

@Composable
private fun PasswordStep(hint: String) {
    var password by remember { mutableStateOf("") }
    Heading("Two-step verification")
    Body(if (hint.isBlank()) "Enter your Telegram password." else "Enter your Telegram password. Hint: $hint")
    OutlinedTextField(
        value = password,
        onValueChange = { password = it },
        label = { Text("Password") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = { Telegram.submitPassword(password) },
        enabled = password.isNotEmpty(),
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Continue") }
}

@Composable
private fun QrStep(link: String) {
    val bitmap = remember(link) { qrBitmap(link, 720) }
    Heading("Scan with Telegram")
    Body("On another device signed in to Telegram, open Settings, Devices, Link Desktop Device, then scan this code.")
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Telegram sign in QR code",
            modifier = Modifier
                .size(minOf(280.dp, LocalWindow.current.width - 64.dp))
                .background(Color.White, RoundedCornerShape(12.dp))
                .padding(10.dp),
        )
    }
}

private fun qrBitmap(text: String, size: Int): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val pixels = IntArray(size * size) { i ->
        if (matrix.get(i % size, i / size)) AndroidColor.BLACK else AndroidColor.WHITE
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}
