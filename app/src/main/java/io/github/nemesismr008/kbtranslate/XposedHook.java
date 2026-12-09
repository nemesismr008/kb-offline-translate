package io.github.nemesismr008.kbtranslate;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class XposedHook implements IXposedHookLoadPackage {

    private static final String TAG = "KBOfflineTranslate";
    private static final String OVERLAY_TAG = "kb_offline_translate_overlay";
    private static final int SERVER_PORT = 47821;
    private static volatile Handler MAIN;
    private static volatile ExecutorService EXECUTOR;

    private static Handler main() {
        if (MAIN == null) {
            MAIN = new Handler(Looper.getMainLooper());
        }
        return MAIN;
    }

    private static ExecutorService executor() {
        if (EXECUTOR == null) {
            EXECUTOR = Executors.newSingleThreadExecutor();
        }
        return EXECUTOR;
    }

    private static final java.util.Map<InputMethodService, WeakReference<View>> INPUT_VIEWS =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    private static final java.util.Set<Class<?>> HOOKED_IMS_CLASSES = java.util.Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>());
    private static String lastOriginalText = null;
    private static String currentSrc = "bn";
    private static String currentTgt = "en";
    private static final java.util.List<String> downloadedLangs = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static boolean pickingSource = true;

    private static final String[][] LANG_OPTIONS = {
            {"bn", "Bengali"}, {"en", "English"}, {"hi", "Hindi"}, {"ar", "Arabic"},
            {"ur", "Urdu"}, {"es", "Spanish"}, {"fr", "French"}, {"de", "German"},
            {"ja", "Japanese"}, {"ko", "Korean"}, {"zh", "Chinese"}, {"pt", "Portuguese"},
            {"ru", "Russian"}, {"tr", "Turkish"}, {"id", "Indonesian"}
    };

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if ("io.github.nemesismr008.kbtranslate".equals(lpparam.packageName)) {
            XposedHelpers.findAndHookMethod(
                    "io.github.nemesismr008.kbtranslate.MainActivity",
                    lpparam.classLoader,
                    "isModuleActive",
                    XC_MethodReplacement.returnConstant(true)
            );
            return;
        }

        try {
            XposedHelpers.findAndHookMethod(
                    InputMethodService.class,
                    "onCreateInputView",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            View v = (View) param.getResult();
                            InputMethodService ims = (InputMethodService) param.thisObject;
                            if (v != null && ims != null) {
                                INPUT_VIEWS.put(ims, new WeakReference<>(v));
                            }
                            hookConcreteComputeInsets(ims);
                        }
                    }
            );

            XposedHelpers.findAndHookMethod(
                    InputMethodService.class,
                    "onStartInputView",
                    EditorInfo.class,
                    boolean.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            InputMethodService ims = (InputMethodService) param.thisObject;
                            hookConcreteComputeInsets(ims);
                            main().post(() -> attachOverlayIfNeeded(ims));
                        }
                    }
            );
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": Hook error: " + t.getMessage());
        }
    }

    private void hookConcreteComputeInsets(InputMethodService ims) {
        if (ims == null) return;
        Class<?> cls = ims.getClass();
        while (cls != null && InputMethodService.class.isAssignableFrom(cls)) {
            if (HOOKED_IMS_CLASSES.add(cls)) {
                try {
                    java.lang.reflect.Method m = cls.getDeclaredMethod("onComputeInsets", InputMethodService.Insets.class);
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            InputMethodService self = (InputMethodService) param.thisObject;
                            InputMethodService.Insets outInsets = (InputMethodService.Insets) param.args[0];
                            extendTouchableInsets(self, outInsets);
                        }
                    });
                } catch (NoSuchMethodException ignored) {
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": hookComputeInsets err on " + cls.getName() + ": " + t.getMessage());
                }
            }
            cls = cls.getSuperclass();
        }
    }

    private void attachOverlayIfNeeded(InputMethodService ims) {
        try {
            ViewGroup container = findInputContainer(ims);
            if (container == null) return;

            View existing = container.findViewWithTag(OVERLAY_TAG);
            if (existing != null) {
                existing.setElevation(120f);
                existing.setTranslationZ(120f);
                existing.bringToFront();
                refreshConfigAsync(ims.getApplicationContext(), existing);
                return;
            }

            Context ctx = ims;
            boolean isDark = (ctx.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    == android.content.res.Configuration.UI_MODE_NIGHT_YES;

            int cBarBg = isDark ? Color.parseColor("#F21B1E26") : Color.parseColor("#F5FFFFFF");
            int cStroke = isDark ? Color.parseColor("#38FFFFFF") : Color.parseColor("#24000000");
            int cChipBg = isDark ? Color.parseColor("#2A2F3A") : Color.parseColor("#EFF2F7");
            int cChipFg = isDark ? Color.parseColor("#E3E2E6") : Color.parseColor("#1A1C1E");
            int cPrimaryBg = isDark ? Color.parseColor("#A8C7FA") : Color.parseColor("#0B57D0");
            int cPrimaryFg = isDark ? Color.parseColor("#062E6F") : Color.parseColor("#FFFFFF");
            int cTonalBg = isDark ? Color.parseColor("#004A77") : Color.parseColor("#D3E3FD");
            int cTonalFg = isDark ? Color.parseColor("#C2E7FF") : Color.parseColor("#041E49");
            int cCloseFg = isDark ? Color.parseColor("#F2B8B5") : Color.parseColor("#B3261E");

            FrameLayout rootOverlay = new FrameLayout(ctx);
            rootOverlay.setTag(OVERLAY_TAG);
            rootOverlay.setElevation(120f);
            rootOverlay.setTranslationZ(120f);
            rootOverlay.setClickable(false);
            rootOverlay.setFocusable(false);

            // Collapsed Material 3 Pill
            TextView pillBtn = makeM3Pill(ctx, "✦ " + currentSrc.toUpperCase() + " → " + currentTgt.toUpperCase(), cBarBg, cChipFg, cStroke, isDark);
            pillBtn.setTag("pill_btn");

            // Expanded Panel (Bar + inline Language Picker)
            LinearLayout expandedPanel = new LinearLayout(ctx);
            expandedPanel.setTag("expanded_panel");
            expandedPanel.setOrientation(LinearLayout.VERTICAL);
            expandedPanel.setGravity(Gravity.END);
            expandedPanel.setVisibility(View.GONE);

            LinearLayout bar = new LinearLayout(ctx);
            bar.setTag("translate_bar");
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(dp(ctx, 8), dp(ctx, 6), dp(ctx, 8), dp(ctx, 6));
            GradientDrawable barBg = new GradientDrawable();
            barBg.setColor(cBarBg);
            barBg.setCornerRadius(dp(ctx, 24));
            barBg.setStroke(dp(ctx, 1), cStroke);
            bar.setBackground(barBg);
            bar.setElevation(120f);

            TextView srcBtn = makeM3Pill(ctx, currentSrc.toUpperCase() + " ▾", cTonalBg, cTonalFg, 0, isDark);
            srcBtn.setTag("src_btn");
            TextView swapBtn = makeM3Pill(ctx, "⇄", cChipBg, cChipFg, 0, isDark);
            swapBtn.setTag("swap_btn");
            TextView tgtBtn = makeM3Pill(ctx, currentTgt.toUpperCase() + " ▾", cTonalBg, cTonalFg, 0, isDark);
            tgtBtn.setTag("tgt_btn");

            TextView translateBtn = makeM3Pill(ctx, "✦ Translate", cPrimaryBg, cPrimaryFg, 0, isDark);
            TextView undoBtn = makeM3Pill(ctx, "↩", cChipBg, cChipFg, 0, isDark);
            TextView closeBtn = makeM3Pill(ctx, "✕", cChipBg, cCloseFg, 0, isDark);

            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            itemLp.setMargins(dp(ctx, 2), 0, dp(ctx, 2), 0);

            bar.addView(srcBtn, itemLp);
            bar.addView(swapBtn, itemLp);
            bar.addView(tgtBtn, itemLp);
            bar.addView(translateBtn, itemLp);
            bar.addView(undoBtn, itemLp);
            bar.addView(closeBtn, itemLp);

            // Inline Language Chip Picker
            android.widget.HorizontalScrollView langPickerScroll = new android.widget.HorizontalScrollView(ctx);
            langPickerScroll.setTag("lang_picker");
            langPickerScroll.setHorizontalScrollBarEnabled(false);
            langPickerScroll.setVisibility(View.GONE);
            langPickerScroll.setPadding(dp(ctx, 6), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6));
            GradientDrawable pickerBg = new GradientDrawable();
            pickerBg.setColor(cBarBg);
            pickerBg.setCornerRadius(dp(ctx, 20));
            pickerBg.setStroke(dp(ctx, 1), cStroke);
            langPickerScroll.setBackground(pickerBg);
            langPickerScroll.setElevation(120f);

            LinearLayout langChipsRow = new LinearLayout(ctx);
            langChipsRow.setTag("lang_chips_row");
            langChipsRow.setOrientation(LinearLayout.HORIZONTAL);
            langPickerScroll.addView(langChipsRow);

            LinearLayout.LayoutParams pickerLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pickerLp.setMargins(0, dp(ctx, 6), 0, 0);

            expandedPanel.addView(bar);
            expandedPanel.addView(langPickerScroll, pickerLp);

            FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.END);
            pillLp.setMargins(0, dp(ctx, 6), dp(ctx, 8), 0);

            FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.END);
            panelLp.setMargins(dp(ctx, 8), dp(ctx, 6), dp(ctx, 8), 0);

            rootOverlay.addView(pillBtn, pillLp);
            rootOverlay.addView(expandedPanel, panelLp);

            pillBtn.setOnClickListener(v -> {
                pillBtn.setVisibility(View.GONE);
                expandedPanel.setAlpha(0f);
                expandedPanel.setScaleX(0.92f);
                expandedPanel.setScaleY(0.92f);
                expandedPanel.setVisibility(View.VISIBLE);
                expandedPanel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150).start();
                rootOverlay.requestLayout();
                refreshConfigAsync(ctx.getApplicationContext(), rootOverlay);
            });

            closeBtn.setOnClickListener(v -> {
                langPickerScroll.setVisibility(View.GONE);
                expandedPanel.setVisibility(View.GONE);
                pillBtn.setAlpha(0f);
                pillBtn.setVisibility(View.VISIBLE);
                pillBtn.animate().alpha(1f).setDuration(120).start();
                rootOverlay.requestLayout();
            });

            View.OnClickListener openPicker = v -> {
                boolean wantSource = (v == srcBtn);
                if (langPickerScroll.getVisibility() == View.VISIBLE && pickingSource == wantSource) {
                    langPickerScroll.setVisibility(View.GONE);
                    rootOverlay.requestLayout();
                    return;
                }
                pickingSource = wantSource;
                populateLangChips(ctx, langChipsRow, langPickerScroll, rootOverlay,
                        cChipBg, cChipFg, cPrimaryBg, cPrimaryFg, cTonalBg, cTonalFg, isDark);
                langPickerScroll.setVisibility(View.VISIBLE);
                rootOverlay.requestLayout();
            };
            srcBtn.setOnClickListener(openPicker);
            tgtBtn.setOnClickListener(openPicker);

            swapBtn.setOnClickListener(v -> {
                String tmp = currentSrc;
                currentSrc = currentTgt;
                currentTgt = tmp;
                updateLabels(rootOverlay);
                rootOverlay.requestLayout();
                executor().execute(() -> {
                    Bundle args = new Bundle();
                    args.putString("source", currentSrc);
                    args.putString("target", currentTgt);
                    callEngine(ctx.getApplicationContext(), "setConfig", args);
                });
            });

            translateBtn.setOnClickListener(v -> performOfflineTranslate(ims, translateBtn));

            undoBtn.setOnClickListener(v -> {
                if (lastOriginalText == null) return;
                InputConnection ic = ims.getCurrentInputConnection();
                if (ic != null) {
                    replaceAllText(ic, lastOriginalText);
                    lastOriginalText = null;
                    Toast.makeText(ims, "Restored original text", Toast.LENGTH_SHORT).show();
                }
            });

            if (container instanceof FrameLayout) {
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP);
                container.addView(rootOverlay, lp);
            } else {
                container.addView(rootOverlay, 0);
            }
            rootOverlay.bringToFront();
            container.requestLayout();
            main().postDelayed(() -> {
                rootOverlay.setElevation(120f);
                rootOverlay.bringToFront();
                rootOverlay.requestLayout();
            }, 250);

            refreshConfigAsync(ctx.getApplicationContext(), rootOverlay);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": attachOverlay error: " + t.getMessage());
        }
    }

    private void performOfflineTranslate(InputMethodService ims, TextView translateBtn) {
        InputConnection ic = ims.getCurrentInputConnection();
        if (ic == null) return;

        String currentText = readAllText(ic);
        if (currentText == null || currentText.trim().isEmpty()) {
            Toast.makeText(ims, "Type something first", Toast.LENGTH_SHORT).show();
            return;
        }

        translateBtn.setText("⏳ ...");
        Context appCtx = ims.getApplicationContext();

        executor().execute(() -> {
            try {
                Bundle args = new Bundle();
                args.putString("text", currentText);
                args.putString("source", currentSrc);
                args.putString("target", currentTgt);
                Bundle res = callEngine(appCtx, "translate", args);
                main().post(() -> {
                    translateBtn.setText("✦ Translate");
                    if (res == null) {
                        Toast.makeText(ims, "Open KB Offline Translate app first", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String err = res.getString("error");
                    if (err != null) {
                        Toast.makeText(ims, err, Toast.LENGTH_LONG).show();
                        return;
                    }
                    String translated = res.getString("translated");
                    if (translated != null && !translated.isEmpty()) {
                        InputConnection latestIc = ims.getCurrentInputConnection();
                        if (latestIc != null) {
                            lastOriginalText = currentText;
                            replaceAllText(latestIc, translated);
                        }
                    }
                });
            } catch (Throwable t) {
                main().post(() -> {
                    translateBtn.setText("✦ Translate");
                    Toast.makeText(ims, "Error: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void refreshConfigAsync(Context ctx, View overlay) {
        executor().execute(() -> {
            try {
                Bundle res = callEngine(ctx, "getConfig", null);
                if (res != null && res.getString("error") == null) {
                    currentSrc = res.getString("source", currentSrc);
                    currentTgt = res.getString("target", currentTgt);
                    java.util.ArrayList<String> dl = res.getStringArrayList("downloaded");
                    if (dl != null) {
                        downloadedLangs.clear();
                        downloadedLangs.addAll(dl);
                    }
                    main().post(() -> updateLabels(overlay));
                }
            } catch (Throwable ignored) {
            }
        });
    }

    private void populateLangChips(Context ctx, LinearLayout row, View pickerScroll, View rootOverlay,
                                   int cChipBg, int cChipFg, int cPrimaryBg, int cPrimaryFg,
                                   int cTonalBg, int cTonalFg, boolean isDark) {
        row.removeAllViews();
        String selected = pickingSource ? currentSrc : currentTgt;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(ctx, 3), 0, dp(ctx, 3), 0);

        for (String[] lang : LANG_OPTIONS) {
            String code = lang[0];
            String name = lang[1];
            boolean isDl = downloadedLangs.contains(code);
            boolean isSel = code.equals(selected);

            int bg = isSel ? cPrimaryBg : (isDl ? cTonalBg : cChipBg);
            int fg = isSel ? cPrimaryFg : (isDl ? cTonalFg : cChipFg);
            String label = (isDl ? "✓ " : "") + name;

            TextView chip = makeM3Pill(ctx, label, bg, fg, 0, isDark);
            chip.setOnClickListener(v -> {
                if (pickingSource) {
                    currentSrc = code;
                } else {
                    currentTgt = code;
                }
                pickerScroll.setVisibility(View.GONE);
                updateLabels(rootOverlay);
                rootOverlay.requestLayout();

                executor().execute(() -> {
                    Bundle args = new Bundle();
                    args.putString("source", currentSrc);
                    args.putString("target", currentTgt);
                    callEngine(ctx.getApplicationContext(), "setConfig", args);
                });
            });
            row.addView(chip, lp);
        }
    }

    private Bundle callEngine(Context ctx, String action, Bundle args) {
        try {
            Bundle res = ctx.getContentResolver().call(Uri.parse("content://io.github.nemesismr008.kbtranslate.provider"), action, null, args);
            if (res != null) return res;
        } catch (Throwable ignored) {
        }
        try (java.net.Socket socket = new java.net.Socket()) {
            socket.connect(new java.net.InetSocketAddress(java.net.InetAddress.getByName("127.0.0.1"), SERVER_PORT), 2000);
            socket.setSoTimeout(15000);
            org.json.JSONObject req = new org.json.JSONObject();
            req.put("action", action);
            if (args != null) {
                if (args.containsKey("text")) req.put("text", args.getString("text"));
                if (args.containsKey("source")) req.put("source", args.getString("source"));
                if (args.containsKey("target")) req.put("target", args.getString("target"));
            }
            java.io.OutputStream out = socket.getOutputStream();
            out.write((req.toString() + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.flush();

            java.io.BufferedReader in = new java.io.BufferedReader(
                    new java.io.InputStreamReader(socket.getInputStream(), java.nio.charset.StandardCharsets.UTF_8));
            String line = in.readLine();
            if (line == null) return null;
            org.json.JSONObject resp = new org.json.JSONObject(line);
            Bundle b = new Bundle();
            if (resp.has("translated")) b.putString("translated", resp.getString("translated"));
            if (resp.has("source")) b.putString("source", resp.getString("source"));
            if (resp.has("target")) b.putString("target", resp.getString("target"));
            if (resp.has("error")) b.putString("error", resp.getString("error"));
            if (resp.has("downloaded")) {
                org.json.JSONArray arr = resp.getJSONArray("downloaded");
                java.util.ArrayList<String> dl = new java.util.ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    dl.add(arr.getString(i));
                }
                b.putStringArrayList("downloaded", dl);
            }
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    private void extendTouchableInsets(InputMethodService ims, InputMethodService.Insets outInsets) {
        try {
            if (outInsets == null) return;
            ViewGroup container = findInputContainer(ims);
            if (container == null) return;
            View overlay = container.findViewWithTag(OVERLAY_TAG);
            if (overlay == null || overlay.getVisibility() != View.VISIBLE) return;

            View pill = overlay.findViewWithTag("pill_btn");
            View panel = overlay.findViewWithTag("expanded_panel");
            View target = (panel != null && panel.getVisibility() == View.VISIBLE) ? panel : pill;
            if (target == null || target.getVisibility() != View.VISIBLE) return;

            int[] loc = new int[2];
            target.getLocationInWindow(loc);
            int w = target.getWidth();
            int h = target.getHeight();
            if (w <= 0 || h <= 0) return;

            int pad = dp(ims, 8);
            android.graphics.Rect r = new android.graphics.Rect(loc[0] - pad, loc[1] - pad, loc[0] + w + pad, loc[1] + h + pad);
            if (outInsets.touchableInsets == InputMethodService.Insets.TOUCHABLE_INSETS_REGION) {
                outInsets.touchableRegion.op(r, android.graphics.Region.Op.UNION);
            } else {
                if (outInsets.contentTopInsets > r.top) outInsets.contentTopInsets = r.top;
                if (outInsets.visibleTopInsets > r.top) outInsets.visibleTopInsets = r.top;
            }
        } catch (Throwable ignored) {
        }
    }

    private void updateLabels(View overlay) {
        TextView pill = overlay.findViewWithTag("pill_btn");
        TextView srcBtn = overlay.findViewWithTag("src_btn");
        TextView tgtBtn = overlay.findViewWithTag("tgt_btn");
        if (pill != null) pill.setText("✦ " + currentSrc.toUpperCase() + " → " + currentTgt.toUpperCase());
        if (srcBtn != null) srcBtn.setText(currentSrc.toUpperCase() + " ▾");
        if (tgtBtn != null) tgtBtn.setText(currentTgt.toUpperCase() + " ▾");
    }

    private ViewGroup findInputContainer(InputMethodService ims) {
        WeakReference<View> ref = INPUT_VIEWS.get(ims);
        View inputView = ref != null ? ref.get() : null;
        if (inputView != null && inputView.getParent() instanceof FrameLayout) {
            return (ViewGroup) inputView.getParent();
        }
        Dialog d = ims.getWindow();
        if (d != null) {
            Window w = d.getWindow();
            if (w != null) {
                View area = w.findViewById(android.R.id.inputArea);
                if (area instanceof ViewGroup) {
                    ViewGroup vg = (ViewGroup) area;
                    for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                        if (vg.getChildAt(i) instanceof FrameLayout) {
                            return (ViewGroup) vg.getChildAt(i);
                        }
                    }
                    return vg;
                }
            }
        }
        return null;
    }

    private String readAllText(InputConnection ic) {
        try {
            ExtractedText et = ic.getExtractedText(new ExtractedTextRequest(), 0);
            if (et != null && et.text != null && et.text.length() > 0) {
                return et.text.toString();
            }
        } catch (Throwable ignored) {
        }
        CharSequence before = ic.getTextBeforeCursor(2000, 0);
        CharSequence after = ic.getTextAfterCursor(2000, 0);
        StringBuilder sb = new StringBuilder();
        if (before != null) sb.append(before);
        if (after != null) sb.append(after);
        return sb.toString();
    }

    private void replaceAllText(InputConnection ic, String newText) {
        ic.beginBatchEdit();
        try {
            ic.finishComposingText();
            CharSequence before = ic.getTextBeforeCursor(5000, 0);
            CharSequence after = ic.getTextAfterCursor(5000, 0);
            int beforeLen = before != null ? before.length() : 0;
            int afterLen = after != null ? after.length() : 0;
            if (beforeLen > 0 || afterLen > 0) {
                ic.deleteSurroundingText(beforeLen, afterLen);
            }
            ic.commitText(newText, 1);
        } finally {
            ic.endBatchEdit();
        }
    }

    private TextView makeM3Pill(Context ctx, String text, int bg, int fg, int stroke, boolean isDark) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(fg);
        tv.setTextSize(12.5f);
        tv.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        tv.setClickable(true);
        tv.setFocusable(false);
        tv.setElevation(120f);
        tv.setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 12), dp(ctx, 6));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bg);
        gd.setCornerRadius(dp(ctx, 18));
        if (stroke != 0) gd.setStroke(dp(ctx, 1), stroke);
        int ripple = isDark ? Color.parseColor("#33FFFFFF") : Color.parseColor("#22000000");
        tv.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ripple), gd, gd));
        return tv;
    }

    private int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }
}
