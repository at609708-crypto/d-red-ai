package com.anmol.dredai;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.speech.RecognizerIntent;
import android.speech.tts.TextToSpeech;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.Executor;

public class MainActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "d_red_ai_prefs";
    private static final String KEY_MEMORY = "owner_memory";

    private TextView tvStatus, tvChat;
    private ScrollView scrollChat;
    private EditText etInput;
    private Button btnUnlock, btnMemory, btnSpeakToggle, btnMic, btnSend;

    private boolean isUnlocked = false;
    private boolean voiceEnabled = true;
    private TextToSpeech tts;
    private final ArrayList<String> history = new ArrayList<>();

    private final ActivityResultLauncher<Intent> voiceLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    ArrayList<String> matches = result.getData().getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
                    if (matches != null && !matches.isEmpty()) {
                        String spoken = matches.get(0);
                        etInput.setText(spoken);
                        handleUserMessage(spoken);
                    }
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        tvChat = findViewById(R.id.tvChat);
        scrollChat = findViewById(R.id.scrollChat);
        etInput = findViewById(R.id.etInput);
        btnUnlock = findViewById(R.id.btnUnlock);
        btnMemory = findViewById(R.id.btnMemory);
        btnSpeakToggle = findViewById(R.id.btnSpeakToggle);
        btnMic = findViewById(R.id.btnMic);
        btnSend = findViewById(R.id.btnSend);

        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                tts.setLanguage(new Locale("hi", "IN"));
            }
        });

        setControlsEnabled(false);

        btnUnlock.setOnClickListener(v -> triggerBiometricUnlock());
        btnMemory.setOnClickListener(v -> showMemoryDialog());
        btnSpeakToggle.setOnClickListener(v -> {
            voiceEnabled = !voiceEnabled;
            btnSpeakToggle.setText(voiceEnabled ? "Voice: ON" : "Voice: OFF");
        });
        btnMic.setOnClickListener(v -> startVoiceInput());
        btnSend.setOnClickListener(v -> {
            String msg = etInput.getText().toString().trim();
            if (!msg.isEmpty()) {
                etInput.setText("");
                handleUserMessage(msg);
            }
        });

        triggerBiometricUnlock();
    }

    private void triggerBiometricUnlock() {
        BiometricManager bm = BiometricManager.from(this);
        int authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG
                | BiometricManager.Authenticators.DEVICE_CREDENTIAL;

        if (bm.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            isUnlocked = true;
            tvStatus.setText("Unlocked (Fallback — set PIN/Biometric in phone)");
            setControlsEnabled(true);
            appendChat("D-RED AI", "Ready, Anmol Thakur.");
            return;
        }

        Executor executor = ContextCompat.getMainExecutor(this);
        BiometricPrompt prompt = new BiometricPrompt(this, executor, new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                isUnlocked = true;
                tvStatus.setText("Unlocked — Owner: Anmol Thakur");
                setControlsEnabled(true);
                appendChat("D-RED AI", "Access granted. Kya kaam hai?");
            }

            @Override
            public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                tvStatus.setText("Locked: " + errString);
            }
        });

        BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                .setTitle("D-RED AI Owner Lock")
                .setSubtitle("Verify fingerprint or PIN")
                .setAllowedAuthenticators(authenticators)
                .build();
        prompt.authenticate(info);
    }

    private void setControlsEnabled(boolean enabled) {
        btnMemory.setEnabled(enabled);
        btnSpeakToggle.setEnabled(enabled);
        btnMic.setEnabled(enabled);
        btnSend.setEnabled(enabled);
        etInput.setEnabled(enabled);
    }

    private void startVoiceInput() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO}, 101);
            return;
        }
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN");
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "Boliyie, Anmol...");
        voiceLauncher.launch(intent);
    }

    private void handleUserMessage(String msg) {
        if (!isUnlocked) {
            appendChat("System", "Pehle Unlock karo.");
            return;
        }
        appendChat("You", msg);
        String lower = msg.toLowerCase(Locale.ROOT).trim();

        if (lower.startsWith("remember:")) {
            String note = msg.substring("remember:".length()).trim();
            saveMemory(note);
            reply("Saved in memory: " + note);
            return;
        }

        if (lower.equals("open settings")) {
            startActivity(new Intent(Settings.ACTION_SETTINGS));
            reply("Settings khol di hai.");
            return;
        }

        if (lower.startsWith("open app ")) {
            String target = lower.substring("open app ".length()).trim();
            if (openAppByName(target)) {
                reply("Opening " + target);
            } else {
                reply("App nahi mila: " + target);
            }
            return;
        }

        if (lower.startsWith("reminder ")) {
            String text = msg.substring("reminder ".length()).trim();
            Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
            i.putExtra(AlarmClock.EXTRA_MESSAGE, text);
            i.putExtra(AlarmClock.EXTRA_SKIP_UI, false);
            try {
                startActivity(i);
                reply("Reminder screen khol di: " + text);
            } catch (Exception e) {
                reply("Clock app intent supported nahi hai.");
            }
            return;
        }

        new Thread(() -> {
            String response = askBrain(msg);
            runOnUiThread(() -> reply(response));
        }).start();
    }

    private boolean openAppByName(String target) {
        PackageManager pm = getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        for (android.content.pm.ResolveInfo info : pm.queryIntentActivities(mainIntent, 0)) {
            String label = info.loadLabel(pm).toString().toLowerCase(Locale.ROOT);
            if (label.contains(target)) {
                Intent launch = pm.getLaunchIntentForPackage(info.activityInfo.packageName);
                if (launch != null) {
                    startActivity(launch);
                    return true;
                }
            }
        }
        return false;
    }

    private String askBrain(String userMsg) {
        String systemPrompt = "You are D-RED AI, personal assistant for Anmol Thakur. Reply in clear Hinglish/Hindi/English matching the user. Saved memory: " + getMemory();
        history.add("User: " + userMsg);
        if (history.size() > 8) {
            history.remove(0);
        }
        String context = TextUtils.join("\n", history);

        String geminiKey = BuildConfig.GEMINI_API_KEY;
        if (geminiKey != null && !geminiKey.isEmpty()) {
            String res = callGemini(geminiKey, systemPrompt + "\n" + context);
            if (res != null) {
                history.add("D-RED AI: " + res);
                return res;
            }
        }

        String groqKey = BuildConfig.GROQ_API_KEY;
        if (groqKey != null && !groqKey.isEmpty()) {
            String res = callGroq(groqKey, systemPrompt, context);
            if (res != null) {
                history.add("D-RED AI: " + res);
                return res;
            }
        }

        return "API keys missing ya network/rate-limit error aaya hai.";
    }

    private String callGemini(String apiKey, String prompt) {
        try {
            URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=" + Uri.encode(apiKey));
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(25000);
            conn.setDoOutput(true);

            JSONObject part = new JSONObject().put("text", prompt);
            JSONObject content = new JSONObject().put("parts", new JSONArray().put(part));
            JSONObject body = new JSONObject().put("contents", new JSONArray().put(content));

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }

            if (conn.getResponseCode() != 200) return null;
            String raw = readStream(conn);
            JSONObject json = new JSONObject(raw);
            return json.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text").trim();
        } catch (Exception e) {
            return null;
        }
    }

    private String callGroq(String apiKey, String systemPrompt, String context) {
        try {
            URL url = new URL("https://api.groq.com/openai/v1/chat/completions");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(25000);
            conn.setDoOutput(true);

            JSONArray messages = new JSONArray()
                    .put(new JSONObject().put("role", "system").put("content", systemPrompt))
                    .put(new JSONObject().put("role", "user").put("content", context));
            JSONObject body = new JSONObject()
                    .put("model", "llama-3.3-70b-versatile")
                    .put("messages", messages);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }

            if (conn.getResponseCode() != 200) return null;
            String raw = readStream(conn);
            JSONObject json = new JSONObject(raw);
            return json.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content").trim();
        } catch (Exception e) {
            return null;
        }
    }

    private String readStream(HttpURLConnection conn) throws Exception {
        try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            return sb.toString();
        }
    }

    private void saveMemory(String note) {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String current = prefs.getString(KEY_MEMORY, "");
        String updated = current.isEmpty() ? note : current + "\n- " + note;
        prefs.edit().putString(KEY_MEMORY, updated).apply();
    }

    private String getMemory() {
        return getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(KEY_MEMORY, "None");
    }

    private void showMemoryDialog() {
        new AlertDialog.Builder(this)
                .setTitle("D-RED AI Memory")
                .setMessage(getMemory())
                .setPositiveButton("Close", null)
                .setNegativeButton("Clear", (d, w) -> {
                    getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().remove(KEY_MEMORY).apply();
                    appendChat("System", "Memory cleared.");
                })
                .show();
    }

    private void reply(String text) {
        appendChat("D-RED AI", text);
        if (voiceEnabled && tts != null) {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "dred_utt");
        }
    }

    private void appendChat(String sender, String text) {
        tvChat.append("\n\n" + sender + ": " + text);
        scrollChat.post(() -> scrollChat.fullScroll(ScrollView.FOCUS_DOWN));
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }
}
