package com.dote.relay.tv

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.data.Auth
import com.dote.relay.data.Telegram
import com.dote.relay.ui.Accent
import com.dote.relay.ui.SignIn
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/**
 * Signing in on a TV: a QR code to scan with Telegram on the phone comes up by itself, since
 * typing on a remote is slow. A phone number and code still work for anyone who prefers them.
 */
@Composable
fun TvSignIn(auth: Auth) {
    val error by Telegram.error.collectAsState()
    var usePhone by rememberSaveable { mutableStateOf(false) }
    var askedQr by rememberSaveable { mutableStateOf(false) }
    // The QR code is the quickest way in from the sofa, so it is offered first, once.
    LaunchedEffect(auth) {
        if (auth == Auth.Phone && !usePhone && !askedQr) { askedQr = true; Telegram.useQr() }
    }
    if (auth == Auth.NeedKeys) return SignIn(auth) // only for builds without Relay's keys

    Row(Modifier.fillMaxSize().background(TvGround).padding(horizontal = 80.dp, vertical = 60.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(64.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Relay", color = Accent, fontSize = 34.sp, fontWeight = FontWeight.Black)
            when {
                auth == Auth.Starting || auth == Auth.Ready -> Waiting("Connecting to Telegram…")
                auth is Auth.Code -> CodeStep(auth.phone)
                auth is Auth.Password -> PasswordStep(auth.hint)
                auth is Auth.UseOfficialApp -> {
                    Heading("One more step")
                    Body(auth.reason)
                    val ok = remember { FocusRequester() }
                    FocusFirst(ok)
                    TvButton("Show QR code", primary = true, focusRequester = ok) { usePhone = false; Telegram.useQr() }
                }
                usePhone || auth == Auth.Phone -> PhoneStep(onQr = { usePhone = false; Telegram.useQr() })
                auth is Auth.Qr -> {
                    Heading("Sign in with your phone")
                    Body("1.  Open Telegram on your phone\n2.  Go to Settings → Devices → Link Desktop Device\n3.  Point the camera at this code")
                    val other = remember { FocusRequester() }
                    FocusFirst(other)
                    TvButton("Use phone number instead", focusRequester = other) { usePhone = true }
                }
            }
            error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 17.sp) }
        }
        if (auth is Auth.Qr && !usePhone) {
            val bitmap = remember(auth.link) { qrBitmap(auth.link, 640).asImageBitmap() }
            Box(Modifier.size(380.dp).background(Color.White, RoundedCornerShape(20.dp)).padding(18.dp)) {
                Image(bitmap, "Telegram sign-in QR code", Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(text, color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black, lineHeight = 44.sp)

@Composable
private fun Body(text: String) = Text(text, color = TvMuted, fontSize = 20.sp, lineHeight = 30.sp)

@Composable
private fun Waiting(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        CircularProgressIndicator(color = Accent)
        Text(text, color = TvMuted, fontSize = 20.sp)
    }
}

@Composable
private fun TvField(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType, focus: FocusRequester, password: Boolean = false, onDone: () -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, fontSize = 16.sp) },
        singleLine = true,
        textStyle = TextStyle(fontSize = 24.sp, color = Color.White),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Color.White, unfocusedBorderColor = TvMuted),
        modifier = Modifier.width(520.dp).focusRequester(focus),
    )
}

@Composable
private fun PhoneStep(onQr: () -> Unit) {
    var phone by rememberSaveable { mutableStateOf("") }
    val field = remember { FocusRequester() }
    FocusFirst(field)
    Heading("Sign in with your number")
    Body("Enter it with the country code, such as +91. Telegram sends a code to the Telegram app on your phone.")
    TvField(phone, { phone = it }, "Phone number", KeyboardType.Phone, field) { if (phone.isNotBlank()) Telegram.submitPhone(phone) }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        TvButton("Send code", primary = true) { if (phone.isNotBlank()) Telegram.submitPhone(phone) }
        TvButton("Use a QR code") { onQr() }
    }
}

@Composable
private fun CodeStep(phone: String) {
    var code by rememberSaveable { mutableStateOf("") }
    val field = remember { FocusRequester() }
    FocusFirst(field)
    Heading("Enter the code")
    Body("Telegram sent it to $phone, in the Telegram app on your phone.")
    TvField(code, { code = it }, "Code", KeyboardType.Number, field) { if (code.isNotBlank()) Telegram.submitCode(code) }
    TvButton("Sign in", primary = true) { if (code.isNotBlank()) Telegram.submitCode(code) }
}

@Composable
private fun PasswordStep(hint: String) {
    var password by remember { mutableStateOf("") }
    val field = remember { FocusRequester() }
    FocusFirst(field)
    Heading("Two-step verification")
    Body(if (hint.isBlank()) "Enter your Telegram password." else "Enter your Telegram password. Hint: $hint")
    TvField(password, { password = it }, "Password", KeyboardType.Password, field, password = true) { if (password.isNotEmpty()) Telegram.submitPassword(password) }
    TvButton("Continue", primary = true) { if (password.isNotEmpty()) Telegram.submitPassword(password) }
}

private fun qrBitmap(text: String, size: Int): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
    val pixels = IntArray(size * size) { i -> if (matrix.get(i % size, i / size)) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}
