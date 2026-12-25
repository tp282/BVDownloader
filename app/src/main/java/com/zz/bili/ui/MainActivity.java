package com.zz.bili.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.zz.bili.R;
import com.zz.bili.core.BiliApi;
import com.zz.bili.core.Browser;
import com.zz.bili.core.BvUtils;
import com.zz.bili.core.Prefs;

/**
 * 模块设置页 + 手动输入 BV 号/链接，直接用系统浏览器打开解析地址下载。
 */
public class MainActivity extends Activity {

    private SharedPreferences sp;
    private EditText etInput;
    private Button btnParse;
    private TextView tvStatus;
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        sp = getSharedPreferences(Prefs.SP_NAME, MODE_PRIVATE);

        bindSwitch(findViewById(R.id.swEnabled), Prefs.KEY_ENABLED, true);
        bindSwitch(findViewById(R.id.swShowButton), Prefs.KEY_SHOW_BUTTON, true);

        etInput = findViewById(R.id.etInput);
        btnParse = findViewById(R.id.btnParse);
        tvStatus = findViewById(R.id.tvStatus);

        btnParse.setOnClickListener(v -> startManualOpen());
        prefillFromClipboard();
    }

    private void bindSwitch(Switch sw, final String key, boolean defValue) {
        sw.setChecked(sp.getBoolean(key, defValue));
        sw.setOnCheckedChangeListener((buttonView, isChecked) ->
                sp.edit().putBoolean(key, isChecked).apply());
    }

    private void prefillFromClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return;
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return;
            CharSequence cs = clip.getItemAt(0).coerceToText(this);
            if (cs == null) return;
            String text = cs.toString();
            if (BvUtils.findBv(text) != null || BvUtils.findShortLink(text) != null) {
                etInput.setText(text);
                etInput.setSelection(etInput.getText().length());
            }
        } catch (Throwable ignored) {
        }
    }

    private void startManualOpen() {
        String text = etInput.getText() == null ? "" : etInput.getText().toString().trim();
        String bv = BvUtils.findBv(text);
        if (bv != null) {
            openInBrowser(bv);
            return;
        }
        String shortLink = BvUtils.findShortLink(text);
        if (shortLink == null) {
            toast("请输入包含 BV 号的文本或视频链接");
            return;
        }
        // 只有 b23.tv 短链：先解析出 BV 号
        btnParse.setEnabled(false);
        tvStatus.setTextColor(getColor(R.color.text_secondary));
        tvStatus.setText("正在解析短链接…");
        new Thread(() -> {
            String resolved = BiliApi.resolveShortLink(shortLink);
            final String found = BvUtils.findBv(resolved);
            main.post(() -> {
                if (isFinishing()) return;
                btnParse.setEnabled(true);
                if (found == null) {
                    tvStatus.setTextColor(getColor(R.color.pink));
                    tvStatus.setText("短链接解析失败，请直接粘贴 BV 号");
                    return;
                }
                etInput.setText(found);
                etInput.setSelection(etInput.getText().length());
                openInBrowser(found);
            });
        }, "bvdownloader-short").start();
    }

    /** 拼出 http://ckapi.sevenbrothers.cn/bili/api?id=BV号，交给系统浏览器。 */
    private void openInBrowser(String bv) {
        String url = Browser.buildUrl(bv);
        boolean ok = Browser.open(this, bv);
        if (ok) {
            tvStatus.setTextColor(getColor(R.color.green));
            tvStatus.setText("已交给浏览器下载：\n" + url);
        } else {
            tvStatus.setTextColor(getColor(R.color.pink));
            tvStatus.setText("未找到可用的浏览器");
            toast("未找到可用的浏览器");
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}