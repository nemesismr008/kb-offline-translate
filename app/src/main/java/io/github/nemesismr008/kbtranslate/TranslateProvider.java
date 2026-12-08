package io.github.nemesismr008.kbtranslate;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.RemoteModelManager;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.TranslateRemoteModel;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import java.util.ArrayList;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class TranslateProvider extends ContentProvider {

    public static final String AUTHORITY = "io.github.nemesismr008.kbtranslate.provider";
    public static final String PREFS_NAME = "kb_translate_prefs";
    public static final String KEY_SOURCE = "source_lang";
    public static final String KEY_TARGET = "target_lang";

    private static final ConcurrentHashMap<String, Translator> TRANSLATOR_CACHE = new ConcurrentHashMap<>();

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Context ctx = getContext();
        if (ctx == null) {
            Bundle err = new Bundle();
            err.putString("error", "Provider context null");
            return err;
        }
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        Bundle result = new Bundle();

        if ("getConfig".equals(method)) {
            result.putString("source", prefs.getString(KEY_SOURCE, TranslateLanguage.BENGALI));
            result.putString("target", prefs.getString(KEY_TARGET, TranslateLanguage.ENGLISH));
            result.putStringArrayList("downloaded", getDownloadedLanguages());
            return result;
        }

        if ("setConfig".equals(method) && extras != null) {
            String src = extras.getString("source");
            String tgt = extras.getString("target");
            SharedPreferences.Editor ed = prefs.edit();
            if (src != null) ed.putString(KEY_SOURCE, src);
            if (tgt != null) ed.putString(KEY_TARGET, tgt);
            ed.apply();
            result.putString("source", prefs.getString(KEY_SOURCE, TranslateLanguage.BENGALI));
            result.putString("target", prefs.getString(KEY_TARGET, TranslateLanguage.ENGLISH));
            return result;
        }

        if ("swap".equals(method)) {
            String src = prefs.getString(KEY_SOURCE, TranslateLanguage.BENGALI);
            String tgt = prefs.getString(KEY_TARGET, TranslateLanguage.ENGLISH);
            prefs.edit().putString(KEY_SOURCE, tgt).putString(KEY_TARGET, src).apply();
            result.putString("source", tgt);
            result.putString("target", src);
            return result;
        }

        if ("translate".equals(method)) {
            String text = extras != null ? extras.getString("text") : arg;
            if (text == null || text.trim().isEmpty()) {
                result.putString("error", "No text to translate");
                return result;
            }
            String src = (extras != null && extras.getString("source") != null)
                    ? extras.getString("source")
                    : prefs.getString(KEY_SOURCE, TranslateLanguage.BENGALI);
            String tgt = (extras != null && extras.getString("target") != null)
                    ? extras.getString("target")
                    : prefs.getString(KEY_TARGET, TranslateLanguage.ENGLISH);

            try {
                Translator translator = getOrCreateTranslator(src, tgt);
                String translated = Tasks.await(translator.translate(text), 10, TimeUnit.SECONDS);
                result.putString("translated", translated);
                result.putString("source", src);
                result.putString("target", tgt);
            } catch (Exception e) {
                String msg = e.getCause() != null ? e.getCause().getMessage() : e.getMessage();
                if (msg == null) msg = e.toString();
                result.putString("error", "Translate failed (" + src + "->" + tgt + "): " + msg);
            }
            return result;
        }

        result.putString("error", "Unknown method: " + method);
        return result;
    }

    private Translator getOrCreateTranslator(String src, String tgt) {
        String key = src + "->" + tgt;
        Translator existing = TRANSLATOR_CACHE.get(key);
        if (existing != null) {
            return existing;
        }
        TranslatorOptions options = new TranslatorOptions.Builder()
                .setSourceLanguage(src)
                .setTargetLanguage(tgt)
                .build();
        Translator created = Translation.getClient(options);
        TRANSLATOR_CACHE.put(key, created);
        return created;
    }

    private ArrayList<String> getDownloadedLanguages() {
        ArrayList<String> list = new ArrayList<>();
        try {
            Set<TranslateRemoteModel> models = Tasks.await(
                    RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel.class),
                    5, TimeUnit.SECONDS
            );
            for (TranslateRemoteModel m : models) {
                list.add(m.getLanguage());
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
