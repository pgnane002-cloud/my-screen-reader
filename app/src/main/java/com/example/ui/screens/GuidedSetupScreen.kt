package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.BuiltInAction
import com.example.data.model.RoutineStep
import com.example.data.model.SpeechLanguage
import com.example.data.model.StepKind
import com.example.service.KeepAliveForegroundService
import com.example.ui.MainViewModel
import com.example.ui.theme.StatusActiveGreen

private const val TOTAL_SETUP_STEPS = 6

@Composable
fun GuidedSetupScreen(
    viewModel: MainViewModel,
    onFinish: () -> Unit,
    onOpenExtensionBuilder: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val speechSettings by viewModel.speechSettings.collectAsStateWithLifecycle()
    val isTelugu = SpeechLanguage.fromCode(speechSettings.languageCode) == SpeechLanguage.TELUGU

    var step by remember { mutableIntStateOf(0) }
    var restrictedDone by remember { mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) }
    var accessibilityDone by remember { mutableStateOf(KeepAliveForegroundService.isAccessibilityServiceEnabled(context)) }
    var notificationsDone by remember { mutableStateOf(isNotificationsGranted(context)) }
    var batteryDone by remember { mutableStateOf(isBatteryUnrestricted(context)) }
    var quickActionName by remember { mutableStateOf("") }
    var quickActionSavedMessage by remember { mutableStateOf("") }

    fun refreshStatuses(announceNewDone: Boolean) {
        val prevA11y = accessibilityDone
        val prevNotif = notificationsDone
        val prevBatt = batteryDone
        accessibilityDone = KeepAliveForegroundService.isAccessibilityServiceEnabled(context)
        notificationsDone = isNotificationsGranted(context)
        batteryDone = isBatteryUnrestricted(context)
        if (announceNewDone) {
            if (!prevA11y && accessibilityDone && step == 2) {
                viewModel.speak(
                    if (isTelugu) "బాగుంది! యాక్సెసిబిలిటీ ఆన్ అయింది. తదుపరి అడుగుకు వెళ్ళండి."
                    else "Great! Accessibility is on. Tap Next to continue."
                )
            } else if (!prevNotif && notificationsDone && step == 3) {
                viewModel.speak(
                    if (isTelugu) "బాగుంది! నోటిఫికేషన్ల అనుమతి పూర్తయింది."
                    else "Great! Notifications are allowed."
                )
            } else if (!prevBatt && batteryDone && step == 4) {
                viewModel.speak(
                    if (isTelugu) "బాగుంది! బ్యాటరీ పరిమితి తీసివేయబడింది."
                    else "Great! Battery is unrestricted."
                )
            }
        }
    }

    DisposableEffect(lifecycleOwner, step, isTelugu) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshStatuses(announceNewDone = true)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationsDone = granted || isNotificationsGranted(context)
        viewModel.speak(
            if (notificationsDone) {
                if (isTelugu) "నోటిఫికేషన్లు అనుమతించబడ్డాయి." else "Notifications allowed."
            } else {
                if (isTelugu) "నోటిఫికేషన్లు ఇంకా ఆన్ కాలేదు. కావాలంటే ఇప్పుడు మళ్ళీ ప్రయత్నించవచ్చు లేదా తర్వాత చేయవచ్చు."
                else "Notifications are not allowed yet. You can try again or continue."
            }
        )
    }

    fun spokenGuidanceForStep(currentStep: Int, te: Boolean): String = when (currentStep) {
        0 -> if (te) {
            "నమస్కారం స్నేహితుడా! మై స్క్రీన్ రీడర్‌కు స్వాగతం. మొదట మీ భాషను ఎంచుకోండి: తెలుగు లేదా ఇంగ్లీష్."
        } else {
            "Welcome friend! I am MyScreenReader. First, choose your language: English or Telugu."
        }
        1 -> if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            if (te) "మీ ఫోన్‌కు ఈ అడుగు అవసరం లేదు. నెక్స్ట్ నొక్కండి."
            else "Your phone does not need Restricted Settings. Tap Next."
        } else if (te) {
            "అడుగు 2: రెస్ట్రిక్టెడ్ సెట్టింగ్స్ అనుమతించండి. ఓపెన్ యాప్ ఇన్ఫో నొక్కండి. కుడి పై మూలలో ఉన్న మూడు చుక్కల మోర్ ఆప్షన్స్ నొక్కండి. అలో రెస్ట్రిక్టెడ్ సెట్టింగ్స్ నొక్కండి. తర్వాత తిరిగి రండి."
        } else {
            "Step 2: Allow restricted settings. Tap Open App Info. Tap More options in the top right corner. Tap Allow restricted settings. Then come back here."
        }
        2 -> if (te) {
            "అడుగు 3: యాక్సెసిబిలిటీ ఆన్ చేయండి. ఓపెన్ యాక్సెసిబిలిటీ నొక్కండి. మై స్క్రీన్ రీడర్ ఎంచుకుని స్విచ్ ఆన్ చేయండి, తర్వాత అలో నొక్కండి."
        } else {
            "Step 3: Turn on Accessibility. Tap Open Accessibility. Find MyScreenReader, turn the switch ON, and tap Allow."
        }
        3 -> if (te) {
            "అడుగు 4: నోటిఫికేషన్లకు అనుమతి ఇవ్వండి. దీని వల్ల యాప్ ఎప్పుడూ పని చేస్తూ ఉంటుంది. అలో నోటిఫికేషన్స్ నొక్కండి."
        } else {
            "Step 4: Allow notifications so MyScreenReader can stay active and tell you important updates. Tap Allow Notifications."
        }
        4 -> if (te) {
            "అడుగు 5: బ్యాటరీ సేవర్ నుండి మినహాయింపు ఇవ్వండి. ఓపెన్ బ్యాటరీ సెట్టింగ్స్ నొక్కండి. మై స్క్రీన్ రీడర్ ఎంచుకుని అన్‌రెస్ట్రిక్టెడ్ లేదా డోంట్ ఆప్టిమైజ్ ఎంచుకోండి."
        } else {
            "Step 5: Stop Android from closing MyScreenReader. Tap Open Battery Settings, pick MyScreenReader, and choose Unrestricted or Don't optimize."
        }
        else -> if (te) {
            "అడుగు 6: మీ స్వంత షార్ట్‌కట్ లేదా ఫంక్షన్ తయారు చేసుకోండి. కింద సాధారణ పదాల్లో రాయండి, లేదా ఎక్స్‌టెన్షన్ బిల్డర్ తెరవండి. పూర్తయితే స్టార్ట్ నొక్కండి."
        } else {
            "Step 6: You can make your own simple shortcut right now, or open Extension Builder anytime. When ready, tap Start Using MyScreenReader."
        }
    }

    LaunchedEffect(step) {
        refreshStatuses(announceNewDone = false)
        viewModel.speak(spokenGuidanceForStep(step, isTelugu))
    }

    BackHandler {
        if (step > 0) step-- else onBack()
    }

    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { if (step > 0) step-- else onBack() },
                modifier = Modifier.testTag("guided_setup_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back"
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isTelugu) "స్నేహపూర్వక సెటప్" else "Guided Setup",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = if (isTelugu) "అడుగు ${step + 1} / $TOTAL_SETUP_STEPS" else "Step ${step + 1} of $TOTAL_SETUP_STEPS",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = { viewModel.speak(spokenGuidanceForStep(step, isTelugu)) },
                modifier = Modifier.testTag("guided_setup_repeat_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.VolumeUp,
                    contentDescription = if (isTelugu) "మళ్ళీ చెప్పు" else "Repeat instructions",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        LinearProgressIndicator(
            progress = { (step + 1).toFloat() / TOTAL_SETUP_STEPS.toFloat() },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite },
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                when (step) {
                    // Step 1: Language
                    0 -> {
                        Icon(
                            imageVector = Icons.Rounded.Translate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = if (isTelugu) "నమస్కారం స్నేహితుడా!" else "Welcome, friend!",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = if (isTelugu) {
                                "నేను మీకు ఒకొక్క అడుగు సులభంగా చెబుతాను. మీరు ఎక్కడా వెతకనవసరం లేదు. ముందు మీ భాషను ఎంచుకోండి."
                            } else {
                                "I will guide you one simple step at a time. You never have to search menus. First, choose your language."
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.updateSpeechSettings { it.copy(languageCode = SpeechLanguage.ENGLISH.code) }
                                    viewModel.speak("English selected. Tap Next to continue.")
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 58.dp)
                                    .testTag("guided_setup_lang_en"),
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(
                                    width = if (!isTelugu) 2.5.dp else 1.dp,
                                    color = if (!isTelugu) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                )
                            ) {
                                Text("English", style = MaterialTheme.typography.titleMedium)
                            }
                            OutlinedButton(
                                onClick = {
                                    viewModel.updateSpeechSettings { it.copy(languageCode = SpeechLanguage.TELUGU.code) }
                                    viewModel.speak("తెలుగు ఎంచుకోబడింది. తదుపరి అడుగు కోసం నెక్స్ట్ నొక్కండి.")
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 58.dp)
                                    .testTag("guided_setup_lang_te"),
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(
                                    width = if (isTelugu) 2.5.dp else 1.dp,
                                    color = if (isTelugu) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                )
                            ) {
                                Text("తెలుగు", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }

                    // Step 2: Restricted Settings
                    1 -> {
                        Icon(
                            imageVector = Icons.Rounded.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = if (isTelugu) "రెస్ట్రిక్టెడ్ సెట్టింగ్స్" else "Restricted Settings",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                if (isTelugu) "ఈ ఫోన్‌లో ఈ అడుగు అవసరం లేదు. నేరుగా నెక్స్ట్ నొక్కండి."
                                else "Your Android version does not require this step. Tap Next."
                            } else if (isTelugu) {
                                "Android 13 లేదా ఆపై ఫోన్లలో యాక్సెసిబిలిటీ ఆన్ చేసే ముందు ఇది అవసరం:\n\n1. కింద 'Open App Info' నొక్కండి.\n2. కుడి పై మూలలో ఉన్న 3 చుక్కల (More options) బటన్ నొక్కండి.\n3. 'Allow restricted settings' నొక్కండి.\n4. ఈ యాప్‌కు తిరిగి రండి."
                            } else {
                                "On Android 13 or newer, do this once before turning on Accessibility:\n\n1. Tap Open App Info below.\n2. Tap More options (three dots) in the top right corner.\n3. Tap Allow restricted settings.\n4. Come back here."
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            Button(
                                onClick = { openAppInfoSettings(context) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 58.dp)
                                    .testTag("guided_setup_open_app_info"),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Text(
                                    text = if (isTelugu) "Open App Info తెరువు" else "Open App Info",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    restrictedDone = true
                                    viewModel.speak(
                                        if (isTelugu) "సరే, నమోదు చేశాను. ఇప్పుడు నెక్స్ట్ నొక్కండి."
                                        else "Marked done. Tap Next to turn on Accessibility."
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .testTag("guided_setup_confirm_restricted"),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                if (restrictedDone) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = StatusActiveGreen)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(
                                    text = if (restrictedDone) {
                                        if (isTelugu) "పూర్తయింది" else "Done"
                                    } else {
                                        if (isTelugu) "నేను అనుమతించాను" else "I allowed it"
                                    }
                                )
                            }
                        }
                    }

                    // Step 3: Accessibility Service
                    2 -> {
                        Icon(
                            imageVector = Icons.Rounded.AccessibilityNew,
                            contentDescription = null,
                            tint = if (accessibilityDone) StatusActiveGreen else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = if (isTelugu) "యాక్సెసిబిలిటీ ఆన్ చేయండి" else "Turn On Accessibility",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        StatusBadge(
                            done = accessibilityDone,
                            doneText = if (isTelugu) "ఆన్‌లో ఉంది!" else "Active — Ready!",
                            pendingText = if (isTelugu) "ఇంకా ఆన్ కాలేదు" else "Not turned on yet"
                        )
                        Text(
                            text = if (isTelugu) {
                                "1. కింద 'Open Accessibility' నొక్కండి.\n2. 'MyScreenReader' లేదా 'Installed apps' లో వెతకండి.\n3. స్విచ్ ఆన్ చేసి, 'Allow' నొక్కండి.\n4. తిరిగి ఈ యాప్‌కు రండి."
                            } else {
                                "1. Tap Open Accessibility below.\n2. Tap Installed apps (or Downloaded apps) and find MyScreenReader.\n3. Turn the switch ON and tap Allow.\n4. Come back here."
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 58.dp)
                                .testTag("guided_setup_open_accessibility"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(
                                text = if (isTelugu) "Open Accessibility తెరువు" else "Open Accessibility",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    // Step 4: Notifications
                    3 -> {
                        Icon(
                            imageVector = Icons.Rounded.Notifications,
                            contentDescription = null,
                            tint = if (notificationsDone) StatusActiveGreen else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = if (isTelugu) "నోటిఫికేషన్లు" else "Notifications",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        StatusBadge(
                            done = notificationsDone,
                            doneText = if (isTelugu) "అనుమతి ఇచ్చారు!" else "Allowed!",
                            pendingText = if (isTelugu) "ఇంకా అనుమతి ఇవ్వలేదు" else "Not allowed yet"
                        )
                        Text(
                            text = if (isTelugu) {
                                "నోటిఫికేషన్లు ఆన్ చేయడం వల్ల స్క్రీన్ రీడర్ బ్యాక్‌గ్రౌండ్‌లో ఆగిపోకుండా పనిచేస్తుంది మరియు డైరెక్ట్ మోడ్ ఆఫ్ చేసే బటన్ అందుబాటులో ఉంటుంది."
                            } else {
                                "Notifications keep MyScreenReader running smoothly and give you an easy button to turn Direct Mode off anytime."
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationsDone) {
                            Button(
                                onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 58.dp)
                                    .testTag("guided_setup_allow_notifications"),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Text(
                                    text = if (isTelugu) "Allow Notifications నొక్కండి" else "Allow Notifications",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }

                    // Step 5: Battery Optimization
                    4 -> {
                        Icon(
                            imageVector = Icons.Rounded.BatteryChargingFull,
                            contentDescription = null,
                            tint = if (batteryDone) StatusActiveGreen else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = if (isTelugu) "బ్యాటరీ సెట్టింగ్" else "Battery Optimization",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        StatusBadge(
                            done = batteryDone,
                            doneText = if (isTelugu) "సెట్టింగ్ పూర్తయింది!" else "Unrestricted!",
                            pendingText = if (isTelugu) "ఇంకా పరిమితిలో ఉంది" else "Still restricted"
                        )
                        Text(
                            text = if (isTelugu) {
                                "ఫోన్ బ్యాటరీ సేవర్ మై స్క్రీన్ రీడర్‌ను ఆపకుండా ఉండాలంటే:\n\n1. కింద 'Open Battery Settings' నొక్కండి.\n2. 'MyScreenReader' ఎంచుకోండి.\n3. 'Unrestricted' లేదా 'Don't optimize' ఎంచుకోండి."
                            } else {
                                "To stop Android from turning MyScreenReader off in the background:\n\n1. Tap Open Battery Settings below.\n2. Find MyScreenReader.\n3. Choose Unrestricted or Don't optimize."
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Button(
                            onClick = { openBatterySettings(context) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 58.dp)
                                .testTag("guided_setup_open_battery"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(
                                text = if (isTelugu) "Open Battery Settings తెరువు" else "Open Battery Settings",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    // Step 6: Create your own simple function
                    else -> {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = if (isTelugu) "మీరు సిద్ధంగా ఉన్నారు!" else "You are ready!",
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = if (isTelugu) {
                                "ఇప్పుడే మీ స్వంత చిన్న ఆటోమేషన్ తయారు చేసుకోవచ్చు. ఉదాహరణకు: 'సమయం చెప్పు' లేదా 'బ్యాటరీ చెప్పు'."
                            } else {
                                "You can also make your own simple shortcut in your own words. Try typing a name for a quick helper below, or open Extension Builder."
                            },
                            style = MaterialTheme.typography.bodyLarge
                        )
                        OutlinedTextField(
                            value = quickActionName,
                            onValueChange = { quickActionName = it },
                            label = {
                                Text(if (isTelugu) "మీ ఫంక్షన్ పేరు" else "Name your quick action")
                            },
                            placeholder = {
                                Text(if (isTelugu) "ఉదా: ఉదయం చెక్" else "Example: Morning check")
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("guided_setup_quick_action_input")
                        )
                        Button(
                            onClick = {
                                val title = quickActionName.trim().ifBlank {
                                    if (isTelugu) "సమయం మరియు బ్యాటరీ" else "Time and Battery"
                                }
                                viewModel.saveStepRoutine(
                                    name = title,
                                    steps = listOf(
                                        RoutineStep(id = "gs_time_${System.currentTimeMillis()}", kindId = StepKind.CURRENT_TIME.id),
                                        RoutineStep(id = "gs_batt_${System.currentTimeMillis()}", kindId = StepKind.BATTERY_LEVEL.id)
                                    )
                                )
                                quickActionSavedMessage = if (isTelugu) {
                                    "సేవ్ అయింది: $title (సమయం మరియు బ్యాటరీ చెబుతుంది)"
                                } else {
                                    "Saved: $title (speaks time and battery)"
                                }
                                quickActionName = ""
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("guided_setup_save_quick_action"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(if (isTelugu) "సమయం & బ్యాటరీ షార్ట్‌కట్ సేవ్ చెయ్" else "Save Time & Battery Shortcut")
                        }
                        if (quickActionSavedMessage.isNotBlank()) {
                            Text(
                                text = quickActionSavedMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = StatusActiveGreen
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.completeGuidedSetup()
                                onOpenExtensionBuilder()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("guided_setup_open_builder"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(if (isTelugu) "చాట్ ఎక్స్‌టెన్షన్ బిల్డర్ తెరువు" else "Create Custom Action by Chat")
                        }
                    }
                }
            }
        }

        // Bottom step controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = {
                    viewModel.completeGuidedSetup()
                    onFinish()
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("guided_setup_skip")
            ) {
                Text(if (isTelugu) "తర్వాత చేస్తాను" else "Finish later")
            }

            Spacer(Modifier.weight(1f))

            if (step < TOTAL_SETUP_STEPS - 1) {
                val canAdvance = when (step) {
                    2 -> accessibilityDone
                    else -> true
                }
                Button(
                    onClick = { step++ },
                    modifier = Modifier
                        .heightIn(min = 54.dp)
                        .testTag("guided_setup_next"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = if (canAdvance) {
                            if (isTelugu) "నెక్స్ట్" else "Next"
                        } else {
                            if (isTelugu) "దాటవేయి" else "Next anyway"
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null)
                }
            } else {
                Button(
                    onClick = {
                        viewModel.completeGuidedSetup()
                        viewModel.speak(
                            if (isTelugu) "సెటప్ పూర్తయింది! స్వాగతం."
                            else "Setup complete! You are ready to use MyScreenReader."
                        )
                        onFinish()
                    },
                    modifier = Modifier
                        .heightIn(min = 54.dp)
                        .testTag("guided_setup_finish"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = if (isTelugu) "ప్రారంభించండి" else "Start Using App",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        // Quick hint card showing default gestures on final step
        if (step == TOTAL_SETUP_STEPS - 1) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = if (isTelugu) "మీ కొత్త సంజ్ఞలు (ఎప్పుడైనా మార్చుకోవచ్చు):" else "Your default gestures (change anytime):",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = if (isTelugu) {
                            "• కుడి/ఎడమ: తదుపరి/ముందు అంశం\n• పైకి/కిందికి: స్క్రోల్\n• 2 వేళ్ళ పైకి/కిందికి: కంట్రోల్ A\n• 2 వేళ్ళ కుడి/ఎడమ: కంట్రోల్ B\n• 3 వేళ్ళ స్వైప్‌లు: ఖాళీ బాక్సులు (మీ ఇష్టం ప్రకారం)"
                        } else {
                            "• Swipe right/left: Next/Previous item\n• Swipe up/down: Proportional scrolling\n• 2-finger up/down: Control A\n• 2-finger left/right: Control B\n• 3-finger swipes: Empty boxes for you to assign"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun StatusBadge(
    done: Boolean,
    doneText: String,
    pendingText: String
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (done) StatusActiveGreen.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (done) Icons.Rounded.CheckCircle else Icons.Rounded.Security,
                contentDescription = null,
                tint = if (done) StatusActiveGreen else MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (done) doneText else pendingText,
                style = MaterialTheme.typography.labelLarge,
                color = if (done) StatusActiveGreen else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun isNotificationsGranted(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
}

private fun isBatteryUnrestricted(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        pm.isIgnoringBatteryOptimizations(context.packageName)
    } else {
        true
    }
}

private fun openAppInfoSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
        data = Uri.fromParts("package", context.packageName, null)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

private fun openBatterySettings(context: Context) {
    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { openAppInfoSettings(context) }
}
