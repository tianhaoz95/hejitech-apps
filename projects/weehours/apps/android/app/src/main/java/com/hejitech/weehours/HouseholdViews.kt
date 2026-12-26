package com.hejitech.weehours

import android.content.ActivityNotFoundException
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.LocalDrink
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NightlightRound
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.hejitech.weehours.core.Baby
import com.hejitech.weehours.core.Caregiver
import com.hejitech.weehours.core.Household
import com.hejitech.weehours.core.LogCoding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(model: AppModel) {
    val context = LocalContext.current
    var householdName by rememberSaveable { mutableStateOf("Our Family") }
    var caregiverName by rememberSaveable { mutableStateOf("Parent") }
    var babyName by rememberSaveable { mutableStateOf("Baby") }
    var dateStr by rememberSaveable {
        mutableStateOf(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()))
    }
    var isExpecting by rememberSaveable { mutableStateOf(false) }
    var bottleMl by rememberSaveable { mutableDoubleStateOf(120.0) }
    var defaultFeed by rememberSaveable { mutableStateOf("bottle") }

    var authMode by rememberSaveable { mutableStateOf("welcome") }
    var joinKind by rememberSaveable { mutableStateOf("code") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var isSignUp by rememberSaveable { mutableStateOf(true) }
    var inviteCode by rememberSaveable { mutableStateOf("") }
    var passToken by rememberSaveable { mutableStateOf("") }
    var emailSheet by rememberSaveable { mutableStateOf(false) }

    val startGoogle = {
        val uri = model.beginGoogleOAuth()
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "No browser app found to complete Google sign-in.", Toast.LENGTH_LONG).show()
        }
    }
    BackHandler(enabled = authMode != "welcome") { authMode = "welcome" }
    if (authMode == "welcome") {
        WelcomeScreen(
            onGoogle = startGoogle,
            onStart = { authMode = "setup" },
            onJoin = { authMode = "join" },
            onEmail = { emailSheet = true },
            onDevEmail = if (BuildConfig.DEBUG) ({ authMode = "email" }) else null
        )
        if (emailSheet) EmailSignInSheet(model) { emailSheet = false }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        TextButton(onClick = { authMode = "welcome" }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground)
            Spacer(Modifier.width(6.dp))
            Text("Back", color = MaterialTheme.colorScheme.onBackground)
        }
        if (authMode == "join") {
            Text(
                "Join a household",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = joinKind == "code", onClick = { joinKind = "code" }, label = { Text("Invite code") })
                FilterChip(selected = joinKind == "pass", onClick = { joinKind = "pass" }, label = { Text("Caregiver pass") })
            }
        }

        when (if (authMode == "join" && joinKind == "pass") "pass" else authMode) {
            "setup" -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Set up your household",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        OutlinedTextField(
                            value = householdName,
                            onValueChange = { householdName = it },
                            label = { Text("Household Name") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = caregiverName,
                            onValueChange = { caregiverName = it },
                            label = { Text("Your Name (e.g. Mom, Dad, Alex)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        HorizontalDivider()
                        OutlinedTextField(
                            value = babyName,
                            onValueChange = { babyName = it },
                            label = { Text(if (isExpecting) "Baby's Name or Nickname" else "Child's Name") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Currently expecting (pregnancy mode)", fontWeight = FontWeight.Medium)
                                Text(
                                    "Enables fetal movement & 10-kick counter",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = isExpecting, onCheckedChange = { isExpecting = it })
                        }
                        OutlinedTextField(
                            value = dateStr,
                            onValueChange = { dateStr = it },
                            label = { Text(if (isExpecting) "Expected Due Date (YYYY-MM-DD)" else "Birth Date (YYYY-MM-DD)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Default Feed:", style = MaterialTheme.typography.bodyMedium)
                            FilterChip(
                                selected = defaultFeed == "bottle",
                                onClick = { defaultFeed = "bottle" },
                                label = { Text("Bottle") }
                            )
                            FilterChip(
                                selected = defaultFeed == "breast",
                                onClick = { defaultFeed = "breast" },
                                label = { Text("Nursing") }
                            )
                        }
                        OutlinedTextField(
                            value = bottleMl.roundToInt().toString(),
                            onValueChange = { v -> v.toDoubleOrNull()?.let { bottleMl = it.coerceIn(15.0, 500.0) } },
                            label = { Text("Standard Bottle Size (ml)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )

                        Button(
                            onClick = {
                                val parsedDate = LogCoding.parseISO(dateStr) ?: Date()
                                val baby = Baby(
                                    id = model.household.babyId,
                                    name = babyName.trim().ifEmpty { "Baby" },
                                    birthDate = if (isExpecting) null else parsedDate,
                                    dueDate = if (isExpecting) parsedDate else null,
                                    bottleMl = bottleMl,
                                    defaultFeed = defaultFeed,
                                    color = "amber"
                                )
                                val cgId = model.service.me
                                val updated = Household(
                                    id = model.household.id,
                                    name = householdName.trim().ifEmpty { "Our Family" },
                                    babies = listOf(baby),
                                    bottleMl = bottleMl,
                                    defaultFeed = defaultFeed,
                                    caregivers = listOf(Caregiver(id = cgId, name = caregiverName.trim().ifEmpty { "Parent" }, role = "parent"))
                                ).apply { trackMovementsIfExpecting() }
                                model.saveHousehold(updated)
                                model.markOnboardingDone()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = WeeColors.Amber)
                        ) {
                            Text("Start Logging", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            "join" -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Join Partner's Household", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = inviteCode,
                            onValueChange = { inviteCode = it.uppercase(Locale.US) },
                            label = { Text("6-Character Invite Code") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = caregiverName,
                            onValueChange = { caregiverName = it },
                            label = { Text("Your Name") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Button(
                            onClick = { model.joinByInviteCode(inviteCode, caregiverName) },
                            enabled = inviteCode.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.GroupAdd, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Join Household")
                        }
                    }
                }
            }

            "pass" -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Redeem Caregiver Pass", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Enter the temporary pass token shared by the parents (grandparent, nanny, or night nurse pass).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = passToken,
                            onValueChange = { passToken = it },
                            label = { Text("Pass Token") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = caregiverName,
                            onValueChange = { caregiverName = it },
                            label = { Text("Your Name") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Button(
                            onClick = { model.redeemCaregiverPass(passToken, caregiverName) },
                            enabled = passToken.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Redeem Pass")
                        }
                    }
                }
            }

            "email" -> {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Email account (debug builds)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        // Email sign-in is off in production (as on iPhone): only Debug builds against
                        // the local stack show it; store builds sign in with Google.
                        if (BuildConfig.DEBUG) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = isSignUp, onClick = { isSignUp = true }, label = { Text("Create Account") })
                            FilterChip(selected = !isSignUp, onClick = { isSignUp = false }, label = { Text("Sign In") })
                        }
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text("Email") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = caregiverName,
                            onValueChange = { caregiverName = it },
                            label = { Text("Your Display Name") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Button(
                            onClick = { model.signInWithEmail(email, password, isSignUp, caregiverName) },
                            enabled = email.isNotBlank() && password.length >= 6,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (isSignUp) "Sign Up & Sync" else "Sign In & Sync")
                        }
                        }
                        // For accounts we hand out (the store reviewers' demo account): never hidden,
                        // never called "review" (skill heji-review-account).
                        TextButton(
                            onClick = { emailSheet = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "Sign in with email",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
    if (emailSheet) EmailSignInSheet(model) { emailSheet = false }
}

/**
 * Email sign-in for accounts Wee Hours gave out, such as the store reviewers' demo account. People
 * sign in with Google; there is no email sign-up or password reset.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmailSignInSheet(model: AppModel, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val canSubmit = !busy && email.isNotBlank() && password.isNotEmpty()
    // Fully expanded, so the keyboard pushes the whole form (and its button) up.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun submit() {
        if (!canSubmit) return
        busy = true
        error = null
        scope.launch {
            val problem = model.signInWithEmailAccount(email, password)
            busy = false
            if (problem == null) onDismiss() else error = problem
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Sign in with email", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                "For accounts Wee Hours gave you. New here? Continue with Google.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { submit() }),
                modifier = Modifier.fillMaxWidth()
            )
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = { submit() },
                enabled = canSubmit,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Sign in")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChildEditorSheet(
    initial: Baby?,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onSave: (Baby) -> Unit,
    onDelete: ((UUID) -> Unit)? = null
) {
    val existing = initial ?: Baby(name = "", birthDate = Date(), color = "amber")
    var name by remember { mutableStateOf(existing.name) }
    var isExpecting by remember { mutableStateOf(existing.isExpected) }
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    var dateText by remember {
        mutableStateOf(
            existing.dueDate?.let { fmt.format(it) }
                ?: existing.birthDate?.let { fmt.format(it) }
                ?: fmt.format(Date())
        )
    }
    var colorKey by remember { mutableStateOf(existing.color ?: "amber") }
    var defaultFeed by remember { mutableStateOf(existing.defaultFeed ?: "bottle") }
    var bottleMlText by remember { mutableStateOf((existing.bottleMl ?: 120.0).roundToInt().toString()) }
    var archived by remember { mutableStateOf(existing.archived) }
    var confirmDelete by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.ChildCare, contentDescription = null, tint = WeeColors.childColor(colorKey))
                Text(
                    text = if (initial == null) "Add Child" else "Edit ${existing.name.ifBlank { "Child" }}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Expecting (Pregnancy mode)", fontWeight = FontWeight.Medium)
                    Text(
                        "Tracks fetal movements & kick counts until birth",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = isExpecting, onCheckedChange = { isExpecting = it })
            }

            OutlinedTextField(
                value = dateText,
                onValueChange = { dateText = it },
                label = { Text(if (isExpecting) "Due Date (YYYY-MM-DD)" else "Birth Date (YYYY-MM-DD)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )

            Text("Color Badge", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf("amber", "sage", "sky", "plum", "coral", "teal").forEach { swatch ->
                    val c = WeeColors.childColor(swatch)
                    val selected = colorKey == swatch
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(c)
                            .border(
                                width = if (selected) 3.dp else 0.dp,
                                color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                shape = CircleShape
                            )
                            .clickable { colorKey = swatch },
                        contentAlignment = Alignment.Center
                    ) {
                        if (selected) {
                            Icon(Icons.Default.Check, contentDescription = swatch, tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            if (!isExpecting) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Default Feed:")
                    FilterChip(
                        selected = defaultFeed == "bottle",
                        onClick = { defaultFeed = "bottle" },
                        label = { Text("Bottle") }
                    )
                    FilterChip(
                        selected = defaultFeed == "breast",
                        onClick = { defaultFeed = "breast" },
                        label = { Text("Nursing") }
                    )
                }

                OutlinedTextField(
                    value = bottleMlText,
                    onValueChange = { bottleMlText = it },
                    label = { Text("Bottle Size (ml)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }

            if (initial != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Archive child (hide from Now bar)")
                    Switch(checked = archived, onCheckedChange = { archived = it })
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (initial != null && canDelete && onDelete != null) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = WeeColors.Crimson)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Delete")
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            val parsedDate = LogCoding.parseISO(dateText) ?: Date()
                            val saved = existing.copy(
                                name = name.trim().ifEmpty { "Baby" },
                                birthDate = if (isExpecting) null else parsedDate,
                                dueDate = if (isExpecting) parsedDate else null,
                                bottleMl = bottleMlText.toDoubleOrNull() ?: 120.0,
                                defaultFeed = defaultFeed,
                                color = colorKey,
                                archived = archived
                            )
                            onSave(saved)
                            onDismiss()
                        }
                    ) {
                        Text("Save")
                    }
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
        }
    }

    if (confirmDelete && initial != null && onDelete != null) {
        val displayName = existing.name.ifBlank { "this child" }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete $displayName?") },
            text = {
                Text("This permanently removes this child's profile and all of their logged entries and photos for everyone in the household. This cannot be undone.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete(existing.id)
                        onDismiss()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = WeeColors.Crimson)
                ) {
                    Text("Delete child")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
}

/** The first screen: who Wee Hours is for, Google sign-in up front, and the quieter ways in. */
@Composable
private fun WelcomeScreen(
    onGoogle: () -> Unit,
    onStart: () -> Unit,
    onJoin: () -> Unit,
    onEmail: () -> Unit,
    onDevEmail: (() -> Unit)?
) {
    val fg = MaterialTheme.colorScheme.onBackground
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .padding(horizontal = 28.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.size(96.dp).clip(RoundedCornerShape(28.dp)).background(WeeColors.Amber),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.NightlightRound, contentDescription = null, tint = Color.White, modifier = Modifier.size(54.dp))
            }
            Spacer(Modifier.height(22.dp))
            Text("Wee Hours", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = fg)
            Spacer(Modifier.height(10.dp))
            Text(
                "Log feeds, diapers and sleep with a tap or your voice, shared with everyone who looks after your baby.",
                style = MaterialTheme.typography.bodyLarge,
                color = muted,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 320.dp)
            )
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                WelcomeFeature(Icons.Default.LocalDrink, "Feeds")
                WelcomeFeature(Icons.Default.WaterDrop, "Diapers")
                WelcomeFeature(Icons.Default.Bedtime, "Sleep")
            }
        }
        Button(
            onClick = onGoogle,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(27.dp),
            colors = ButtonDefaults.buttonColors(containerColor = WeeColors.Amber, contentColor = Color(0xFF2B1A05))
        ) {
            Box(
                modifier = Modifier.size(24.dp).clip(CircleShape).background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Text("G", color = Color(0xFF4285F4), fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            Spacer(Modifier.width(12.dp))
            Text("Continue with Google", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(27.dp),
            border = BorderStroke(1.dp, muted.copy(alpha = 0.5f)),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = fg)
        ) {
            Text("Start without an account", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onJoin) { Text("Have an invite code?", color = WeeColors.Amber, fontWeight = FontWeight.Medium) }
            Text("·", color = muted)
            // For accounts we hand out (the store reviewers' demo account): never hidden,
            // never called "review" (skill heji-review-account).
            TextButton(onClick = onEmail) { Text("Sign in with email", color = WeeColors.Amber, fontWeight = FontWeight.Medium) }
        }
        if (onDevEmail != null) {
            TextButton(onClick = onDevEmail) {
                Text("Email sign-up (debug builds)", style = MaterialTheme.typography.bodySmall, color = muted)
            }
        }
        Text(
            "Without an account, your log stays on this phone. Sign in any time to share it.",
            style = MaterialTheme.typography.bodySmall,
            color = muted,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun WelcomeFeature(icon: ImageVector, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier.size(48.dp).clip(CircleShape).background(WeeColors.Amber.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = WeeColors.Amber, modifier = Modifier.size(24.dp))
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
