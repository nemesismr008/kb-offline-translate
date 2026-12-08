package io.github.nemesismr008.kbtranslate;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.TranslateRemoteModel;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {

    private static final String[][] LANGUAGES = {
            {TranslateLanguage.BENGALI, "Bengali", "বাংলা"},
            {TranslateLanguage.ENGLISH, "English", "English"},
            {TranslateLanguage.HINDI, "Hindi", "हिन्दी"},
            {TranslateLanguage.ARABIC, "Arabic", "العربية"},
            {TranslateLanguage.URDU, "Urdu", "اردو"},
            {TranslateLanguage.SPANISH, "Spanish", "Español"},
            {TranslateLanguage.FRENCH, "French", "Français"},
            {TranslateLanguage.GERMAN, "German", "Deutsch"},
            {TranslateLanguage.JAPANESE, "Japanese", "日本語"},
            {TranslateLanguage.KOREAN, "Korean", "한국어"},
            {TranslateLanguage.CHINESE, "Chinese", "中文"},
            {TranslateLanguage.PORTUGUESE, "Portuguese", "Português"},
            {TranslateLanguage.RUSSIAN, "Russian", "Русский"},
            {TranslateLanguage.TURKISH, "Turkish", "Türkçe"},
            {TranslateLanguage.INDONESIAN, "Indonesian", "Bahasa Indonesia"}
    };

    private SharedPreferences prefs;
    private final RemoteModelManager modelManager = RemoteModelManager.getInstance();
    private final Set<String> downloadedLangs = new HashSet<>();
    private final Map<String, TextView> langStatusMap = new HashMap<>();
    private final Map<String, TextView> langActionMap = new HashMap<>();
    private final Map<String, LinearLayout> langRowMap = new HashMap<>();

    private Spinner srcSpinner;
    private Spinner tgtSpinner;
    private TextView testOutput;
    private LinearLayout testResultCard;

    private boolean isDark;
    private int cBg, cSurface, cSurfaceVar, cOutline, cPrimary, cOnPrimary, cPrimaryCont, cOnPrimaryCont;
    private int cText, cTextSub, cSuccessBg, cSuccessFg, cErrorBg, cErrorFg, cDangerBg, cDangerFg;

    public static boolean isModuleActive() {
        return false;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(TranslateProvider.PREFS_NAME, MODE_PRIVATE);

        android.content.Intent svc = new android.content.Intent(this, TranslateServerService.class);
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            startForegroundService(svc);
        } else {
            startService(svc);
        }

        initThemeColors();

        Window w = getWindow();
        if (w != null) {
            w.setStatusBarColor(cBg);
            w.setNavigationBarColor(cBg);
            if (!isDark && android.os.Build.VERSION.SDK_INT >= 23) {
                w.getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            }
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(cBg);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(20), dp(18), dp(32));
        scroll.addView(root);

        // Header
        TextView title = new TextView(this);
        title.setText("KB Offline Translate");
        title.setTextSize(26);
        title.setTextColor(cText);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("On-device neural translation for any keyboard");
        subtitle.setTextSize(13);
        subtitle.setTextColor(cTextSub);
        subtitle.setPadding(0, dp(2), 0, dp(16));
        root.addView(subtitle);

        // Status Card
        boolean active = isModuleActive();
        LinearLayout statusCard = makeCard(active ? cSuccessBg : cErrorBg, 0);
        statusCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        TextView statusTitle = new TextView(this);
        statusTitle.setText(active ? "●  LSPosed Hook Active" : "○  LSPosed Hook Inactive");
        statusTitle.setTextSize(15);
        statusTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        statusTitle.setTextColor(active ? cSuccessFg : cErrorFg);
        statusCard.addView(statusTitle);

        TextView statusDesc = new TextView(this);
        statusDesc.setText(active
                ? "Floating translate pill is enabled for your scoped keyboards."
                : "Enable this module in LSPosed Manager, scope Gboard/Pixelboard, then force-stop the keyboard.");
        statusDesc.setTextSize(12.5f);
        statusDesc.setTextColor(active ? cSuccessFg : cErrorFg);
        statusDesc.setAlpha(0.88f);
        statusDesc.setPadding(0, dp(4), 0, 0);
        statusCard.addView(statusDesc);
        addWithBottomMargin(root, statusCard, 14);

        // Direction Card
        LinearLayout dirCard = makeCard(cSurface, cOutline);
        TextView dirLabel = makeSectionTitle("Translation Direction");
        dirCard.addView(dirLabel);

        String[] labels = new String[LANGUAGES.length];
        for (int i = 0; i < LANGUAGES.length; i++) {
            labels[i] = LANGUAGES[i][1] + " (" + LANGUAGES[i][0].toUpperCase(Locale.ROOT) + ")";
        }

        LinearLayout pairRow = new LinearLayout(this);
        pairRow.setOrientation(LinearLayout.HORIZONTAL);
        pairRow.setGravity(Gravity.CENTER_VERTICAL);
        pairRow.setPadding(0, dp(10), 0, dp(2));

        srcSpinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels);
        srcSpinner.setAdapter(adapter);
        srcSpinner.setBackground(makeRoundedBg(cSurfaceVar, cOutline, 14));
        srcSpinner.setPadding(dp(8), dp(4), dp(8), dp(4));
        srcSpinner.setSelection(indexOfLang(prefs.getString(TranslateProvider.KEY_SOURCE, TranslateLanguage.BENGALI)));

        TextView swapBtn = makePillButton("⇄", cPrimaryCont, cOnPrimaryCont, 18);
        swapBtn.setPadding(dp(14), dp(10), dp(14), dp(10));

        tgtSpinner = new Spinner(this);
        tgtSpinner.setAdapter(adapter);
        tgtSpinner.setBackground(makeRoundedBg(cSurfaceVar, cOutline, 14));
        tgtSpinner.setPadding(dp(8), dp(4), dp(8), dp(4));
        tgtSpinner.setSelection(indexOfLang(prefs.getString(TranslateProvider.KEY_TARGET, TranslateLanguage.ENGLISH)));

        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        swLp.setMargins(dp(8), 0, dp(8), 0);

        pairRow.addView(srcSpinner, spLp);
        pairRow.addView(swapBtn, swLp);
        pairRow.addView(tgtSpinner, spLp);
        dirCard.addView(pairRow);
        addWithBottomMargin(root, dirCard, 14);

        AdapterView.OnItemSelectedListener onSel = new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                prefs.edit()
                        .putString(TranslateProvider.KEY_SOURCE, LANGUAGES[srcSpinner.getSelectedItemPosition()][0])
                        .putString(TranslateProvider.KEY_TARGET, LANGUAGES[tgtSpinner.getSelectedItemPosition()][0])
                        .apply();
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        };
        srcSpinner.setOnItemSelectedListener(onSel);
        tgtSpinner.setOnItemSelectedListener(onSel);

        swapBtn.setOnClickListener(v -> {
            int s = srcSpinner.getSelectedItemPosition();
            int t = tgtSpinner.getSelectedItemPosition();
            srcSpinner.setSelection(t);
            tgtSpinner.setSelection(s);
        });

        // Quick Test Card
        LinearLayout testCard = makeCard(cSurface, cOutline);
        testCard.addView(makeSectionTitle("Quick Offline Test"));

        EditText testInput = new EditText(this);
        testInput.setHint("Type text to translate offline...");
        testInput.setHintTextColor(cTextSub);
        testInput.setTextColor(cText);
        testInput.setTextSize(14);
        testInput.setMinLines(2);
        testInput.setGravity(Gravity.TOP | Gravity.START);
        testInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        testInput.setBackground(makeRoundedBg(cSurfaceVar, cOutline, 14));
        LinearLayout.LayoutParams tiLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tiLp.setMargins(0, dp(10), 0, dp(10));
        testCard.addView(testInput, tiLp);

        TextView testBtn = makePillButton("✦  Translate Offline", cPrimary, cOnPrimary, 14);
        testBtn.setGravity(Gravity.CENTER);
        testBtn.setPadding(dp(16), dp(12), dp(16), dp(12));
        testCard.addView(testBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        testResultCard = new LinearLayout(this);
        testResultCard.setOrientation(LinearLayout.VERTICAL);
        testResultCard.setPadding(dp(14), dp(12), dp(14), dp(12));
        testResultCard.setBackground(makeRoundedBg(cPrimaryCont, 0, 14));
        testResultCard.setVisibility(View.GONE);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        trLp.setMargins(0, dp(10), 0, 0);

        testOutput = new TextView(this);
        testOutput.setTextSize(15);
        testOutput.setTextColor(cOnPrimaryCont);
        testResultCard.addView(testOutput);

        TextView copyBtn = new TextView(this);
        copyBtn.setText("Copy result");
        copyBtn.setTextSize(12);
        copyBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        copyBtn.setTextColor(cOnPrimaryCont);
        copyBtn.setPadding(0, dp(8), 0, 0);
        copyBtn.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Translated", testOutput.getText()));
                Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show();
            }
        });
        testResultCard.addView(copyBtn);
        testCard.addView(testResultCard, trLp);
        addWithBottomMargin(root, testCard, 14);

        testBtn.setOnClickListener(v -> {
            String txt = testInput.getText().toString().trim();
            if (txt.isEmpty()) return;
            String src = LANGUAGES[srcSpinner.getSelectedItemPosition()][0];
            String tgt = LANGUAGES[tgtSpinner.getSelectedItemPosition()][0];
            testResultCard.setVisibility(View.VISIBLE);
            testOutput.setText("Translating...");
            TranslatorOptions opts = new TranslatorOptions.Builder()
                    .setSourceLanguage(src)
                    .setTargetLanguage(tgt)
                    .build();
            Translator tr = Translation.getClient(opts);
            tr.translate(txt)
                    .addOnSuccessListener(res -> testOutput.setText(res))
                    .addOnFailureListener(e -> testOutput.setText("Download both " + src.toUpperCase() + " and " + tgt.toUpperCase() + " packs below first."));
        });

        // Offline Packs Card
        LinearLayout packsCard = makeCard(cSurface, cOutline);
        packsCard.addView(makeSectionTitle("Offline Language Packs"));

        TextView packsSub = new TextView(this);
        packsSub.setText("Download ~30 MB models once to translate anywhere without internet.");
        packsSub.setTextSize(12.5f);
        packsSub.setTextColor(cTextSub);
        packsSub.setPadding(0, dp(2), 0, dp(10));
        packsCard.addView(packsSub);

        EditText searchBox = new EditText(this);
        searchBox.setHint("Search languages...");
        searchBox.setHintTextColor(cTextSub);
        searchBox.setTextColor(cText);
        searchBox.setTextSize(14);
        searchBox.setSingleLine(true);
        searchBox.setPadding(dp(14), dp(10), dp(14), dp(10));
        searchBox.setBackground(makeRoundedBg(cSurfaceVar, cOutline, 24));
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sbLp.setMargins(0, 0, 0, dp(10));
        packsCard.addView(searchBox, sbLp);

        for (int i = 0; i < LANGUAGES.length; i++) {
            final String code = LANGUAGES[i][0];
            final String engName = LANGUAGES[i][1];
            final String nativeName = LANGUAGES[i][2];

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(4), dp(10), dp(4), dp(10));

            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);

            TextView nameTv = new TextView(this);
            nameTv.setText(engName + (engName.equals(nativeName) ? "" : "  ·  " + nativeName));
            nameTv.setTextSize(15);
            nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            nameTv.setTextColor(cText);
            textCol.addView(nameTv);

            TextView statusTv = new TextView(this);
            statusTv.setText("Checking...");
            statusTv.setTextSize(12);
            statusTv.setTextColor(cTextSub);
            textCol.addView(statusTv);
            langStatusMap.put(code, statusTv);

            row.addView(textCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView actionBtn = makePillButton("...", cPrimaryCont, cOnPrimaryCont, 13);
            actionBtn.setPadding(dp(14), dp(8), dp(14), dp(8));
            actionBtn.setOnClickListener(v -> handleModelClick(code));
            langActionMap.put(code, actionBtn);
            row.addView(actionBtn);

            langRowMap.put(code, row);
            packsCard.addView(row);

            if (i < LANGUAGES.length - 1) {
                View div = new View(this);
                div.setBackgroundColor(cOutline);
                div.setAlpha(0.5f);
                packsCard.addView(div, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 1));
            }
        }

        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String q = s.toString().toLowerCase(Locale.ROOT).trim();
                for (String[] lang : LANGUAGES) {
                    String code = lang[0];
                    boolean match = q.isEmpty()
                            || lang[1].toLowerCase(Locale.ROOT).contains(q)
                            || lang[2].toLowerCase(Locale.ROOT).contains(q)
                            || code.contains(q);
                    LinearLayout row = langRowMap.get(code);
                    if (row != null) row.setVisibility(match ? View.VISIBLE : View.GONE);
                }
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        root.addView(packsCard);
        setContentView(scroll);
        refreshDownloadedModels();
    }

    private void initThemeColors() {
        int night = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        isDark = (night == Configuration.UI_MODE_NIGHT_YES);
        if (isDark) {
            cBg = Color.parseColor("#111318");
            cSurface = Color.parseColor("#1B1E26");
            cSurfaceVar = Color.parseColor("#252932");
            cOutline = Color.parseColor("#353A46");
            cPrimary = Color.parseColor("#A8C7FA");
            cOnPrimary = Color.parseColor("#062E6F");
            cPrimaryCont = Color.parseColor("#004A77");
            cOnPrimaryCont = Color.parseColor("#C2E7FF");
            cText = Color.parseColor("#E3E2E6");
            cTextSub = Color.parseColor("#9AA0A6");
            cSuccessBg = Color.parseColor("#122B1A");
            cSuccessFg = Color.parseColor("#81C995");
            cErrorBg = Color.parseColor("#3B1618");
            cErrorFg = Color.parseColor("#F28B82");
            cDangerBg = Color.parseColor("#3B1D21");
            cDangerFg = Color.parseColor("#F2B8B5");
        } else {
            cBg = Color.parseColor("#F4F6FA");
            cSurface = Color.parseColor("#FFFFFF");
            cSurfaceVar = Color.parseColor("#EFF2F7");
            cOutline = Color.parseColor("#DCE1EA");
            cPrimary = Color.parseColor("#0B57D0");
            cOnPrimary = Color.parseColor("#FFFFFF");
            cPrimaryCont = Color.parseColor("#D3E3FD");
            cOnPrimaryCont = Color.parseColor("#041E49");
            cText = Color.parseColor("#1A1C1E");
            cTextSub = Color.parseColor("#5E6368");
            cSuccessBg = Color.parseColor("#E6F4EA");
            cSuccessFg = Color.parseColor("#137333");
            cErrorBg = Color.parseColor("#FCE8E6");
            cErrorFg = Color.parseColor("#C5221F");
            cDangerBg = Color.parseColor("#FADBD8");
            cDangerFg = Color.parseColor("#9E1C1A");
        }
    }

    private LinearLayout makeCard(int bg, int stroke) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setBackground(makeRoundedBg(bg, stroke, 20));
        return card;
    }

    private TextView makeSectionTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(16);
        tv.setTextColor(cText);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return tv;
    }

    private Drawable makeRoundedBg(int bg, int stroke, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bg);
        gd.setCornerRadius(dp(radiusDp));
        if (stroke != 0) gd.setStroke(dp(1), stroke);
        return gd;
    }

    private TextView makePillButton(String text, int bg, int fg, int textSp) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(fg);
        tv.setTextSize(textSp);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setClickable(true);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(bg);
        mask.setCornerRadius(dp(20));
        int rippleColor = isDark ? Color.parseColor("#33FFFFFF") : Color.parseColor("#22000000");
        tv.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), mask, mask));
        return tv;
    }

    private void addWithBottomMargin(LinearLayout parent, View child, int marginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(marginDp));
        parent.addView(child, lp);
    }

    private void refreshDownloadedModels() {
        modelManager.getDownloadedModels(TranslateRemoteModel.class)
                .addOnSuccessListener(models -> {
                    downloadedLangs.clear();
                    for (TranslateRemoteModel m : models) {
                        downloadedLangs.add(m.getLanguage());
                    }
                    for (Map.Entry<String, TextView> entry : langActionMap.entrySet()) {
                        String code = entry.getKey();
                        TextView btn = entry.getValue();
                        TextView st = langStatusMap.get(code);
                        if (downloadedLangs.contains(code)) {
                            if (st != null) {
                                st.setText("Downloaded · Ready offline");
                                st.setTextColor(cSuccessFg);
                            }
                            styleActionPill(btn, "Remove", cDangerBg, cDangerFg);
                        } else {
                            if (st != null) {
                                st.setText("Not downloaded · ~30 MB");
                                st.setTextColor(cTextSub);
                            }
                            styleActionPill(btn, "Download", cPrimaryCont, cOnPrimaryCont);
                        }
                        btn.setEnabled(true);
                    }
                })
                .addOnFailureListener(e -> Toast.makeText(this, "Error checking models: " + e.getMessage(), Toast.LENGTH_SHORT).show());
    }

    private void styleActionPill(TextView tv, String text, int bg, int fg) {
        tv.setText(text);
        tv.setTextColor(fg);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(bg);
        mask.setCornerRadius(dp(20));
        int rippleColor = isDark ? Color.parseColor("#33FFFFFF") : Color.parseColor("#22000000");
        tv.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), mask, mask));
    }

    private void handleModelClick(String code) {
        TextView btn = langActionMap.get(code);
        TextView st = langStatusMap.get(code);
        if (btn == null) return;
        TranslateRemoteModel model = new TranslateRemoteModel.Builder(code).build();
        if (downloadedLangs.contains(code)) {
            btn.setEnabled(false);
            btn.setText("Removing...");
            modelManager.deleteDownloadedModel(model)
                    .addOnSuccessListener(v -> refreshDownloadedModels())
                    .addOnFailureListener(e -> {
                        Toast.makeText(this, "Delete failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                        refreshDownloadedModels();
                    });
        } else {
            btn.setEnabled(false);
            btn.setText("Downloading...");
            if (st != null) st.setText("Downloading offline model...");
            DownloadConditions cond = new DownloadConditions.Builder().build();
            modelManager.download(model, cond)
                    .addOnSuccessListener(v -> {
                        Toast.makeText(this, "Downloaded: " + code.toUpperCase(Locale.ROOT), Toast.LENGTH_SHORT).show();
                        refreshDownloadedModels();
                    })
                    .addOnFailureListener(e -> {
                        Toast.makeText(this, "Download failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        refreshDownloadedModels();
                    });
        }
    }

    private int indexOfLang(String code) {
        for (int i = 0; i < LANGUAGES.length; i++) {
            if (LANGUAGES[i][0].equals(code)) return i;
        }
        return 0;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
