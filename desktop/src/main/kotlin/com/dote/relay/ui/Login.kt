package com.dote.relay.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.data.Auth
import com.dote.relay.data.Telegram
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.awt.image.BufferedImage

/** The same sign-in steps as the phone: API keys, then phone and code, or a QR code, then the 2FA password. */
@Composable
fun SignIn(auth: Auth) {
    val error by Telegram.error.collectAsState()
    Box(Modifier.fillMaxSize().background(Ground), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Spacer(Modifier.height(48.dp))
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
private fun Field(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType = KeyboardType.Text, password: Boolean = false, onDone: () -> Unit = {}) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun KeysStep() {
    var id by remember { mutableStateOf("") }
    var hash by remember { mutableStateOf("") }
    val parsed = id.trim().toIntOrNull()
    val submit = { if (parsed != null && hash.isNotBlank()) Telegram.saveKeys(parsed, hash) }
    Heading("Connect Relay to Telegram")
    Body("Create a free app at my.telegram.org, under API development tools, then enter its API ID and hash. They stay on this PC, in your Windows account's app data.")
    Field(id, { id = it }, "API ID", KeyboardType.Number)
    Field(hash, { hash = it }, "API hash", onDone = submit)
    Button(onClick = submit, enabled = parsed != null && hash.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Continue") }
}

@Composable
private fun PhoneStep() {
    var phone by remember { mutableStateOf("") }
    Heading("Sign in to Telegram")
    Body("Scan a QR code with Telegram on your phone, or enter your number with its country code and Telegram will send you a code.")
    Button(onClick = Telegram::useQr, modifier = Modifier.fillMaxWidth()) { Text("Sign in with a QR code") }
    Spacer(Modifier.height(8.dp))
    Field(phone, { phone = it }, "Phone number", KeyboardType.Phone, onDone = { if (phone.isNotBlank()) Telegram.submitPhone(phone) })
    TextButton(onClick = { Telegram.submitPhone(phone) }, enabled = phone.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Send code") }
}

@Composable
private fun CodeStep(phone: String) {
    var code by remember { mutableStateOf("") }
    Heading("Enter the code")
    Body("Telegram sent it to $phone.")
    Field(code, { code = it }, "Code", KeyboardType.Number, onDone = { if (code.isNotBlank()) Telegram.submitCode(code) })
    Button(onClick = { Telegram.submitCode(code) }, enabled = code.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Sign in") }
}

@Composable
private fun PasswordStep(hint: String) {
    var password by remember { mutableStateOf("") }
    Heading("Two-step verification")
    Body(if (hint.isBlank()) "Enter your Telegram password." else "Enter your Telegram password. Hint: $hint")
    Field(password, { password = it }, "Password", KeyboardType.Password, password = true, onDone = { if (password.isNotEmpty()) Telegram.submitPassword(password) })
    Button(onClick = { Telegram.submitPassword(password) }, enabled = password.isNotEmpty(), modifier = Modifier.fillMaxWidth()) { Text("Continue") }
}

@Composable
private fun QrStep(link: String) {
    val bitmap = remember(link) { qrBitmap(link, 560) }
    Heading("Scan with Telegram")
    Body("On your phone, open Telegram, then Settings, Devices, Link Desktop Device, and scan this code.")
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Image(
            bitmap = bitmap,
            contentDescription = "Telegram sign in QR code",
            modifier = Modifier.size(280.dp).background(Color.White, RoundedCornerShape(12.dp)).padding(10.dp),
        )
    }
}

private fun qrBitmap(text: String, size: Int): ImageBitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val image = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
    for (x in 0 until size) for (y in 0 until size) image.setRGB(x, y, if (matrix.get(x, y)) 0x000000 else 0xFFFFFF)
    return image.toComposeImageBitmap()
}
