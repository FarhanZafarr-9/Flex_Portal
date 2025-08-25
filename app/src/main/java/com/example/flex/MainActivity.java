package com.example.flex;

import static android.webkit.WebViewClient.ERROR_CONNECT;
import static android.webkit.WebViewClient.ERROR_HOST_LOOKUP;

import android.Manifest;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Environment;
import android.os.Looper;

import androidx.annotation.NonNull;

import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.progressindicator.LinearProgressIndicator;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.Objects;

public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private boolean firstPage = true;
    private SwipeRefreshLayout swipeRefreshLayout;
    private boolean redirectInProgress = false;
    private LinearLayout errorView;
    private TextView errorMessage;
    private TextView errorCode;
    private Button retryButton;
    private LinearProgressIndicator progressIndicator;
    private View loaderView;
    private static final String TAG = "FlexApp";
    private final Handler timeoutHandler = new Handler();
    private Runnable timeoutRunnable;
    private boolean isRetrying = false;

    private static final int STORAGE_PERMISSION_CODE = 100;
    private static final int MANAGE_STORAGE_CODE = 2296;

    // URLs
    public static final String BASE_URL = "https://flexstudent.nu.edu.pk/";
    private static final String LOGIN_URL = BASE_URL + "Login";
    private static final String MARKS_URL = BASE_URL + "Student/StudentMarks?semid=20251";

    private static final String PREFS_NAME = "AppPrefs";
    private static final String PREF_LAST_SHOWN_VERSION = "LastShownVersion";
    private static final String PREF_LAST_UPDATE_CHECK = "last_update_check";
    private static final long UPDATE_CHECK_INTERVAL = 24 * 60 * 60 * 1000; // 24 hours

    private boolean shouldShowUpdateDialog(String currentVersion) {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String lastShownVersion = prefs.getString(PREF_LAST_SHOWN_VERSION, "");
        return !currentVersion.equals(lastShownVersion);
    }

    private void markVersionShown(String version) {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(PREF_LAST_SHOWN_VERSION, version).apply();
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        initializeViews();
        setupWebView();
        setupSwipeRefresh();
        setupRetryButton();

        // Request storage permission when the app starts
        if (!hasStoragePermission()) {
            requestStoragePermission();
        } else {
            loadInitialPage();
        }
        checkForUpdate();
    }

    private void initializeViews() {
        webView = findViewById(R.id.webview);
        errorView = findViewById(R.id.error_view);
        errorMessage = findViewById(R.id.error_message);
        errorCode = findViewById(R.id.error_code);
        retryButton = findViewById(R.id.retry_button);
        progressIndicator = findViewById(R.id.progress_indicator);
        loaderView = findViewById(R.id.loader_view);
        swipeRefreshLayout = findViewById(R.id.swipe_refresh);
    }

    private void setupSwipeRefresh() {
        swipeRefreshLayout.setProgressViewOffset(false, 0, 170);
        swipeRefreshLayout.setOnChildScrollUpCallback((parent, child) -> webView.getScrollY() > 0);
        swipeRefreshLayout.setColorSchemeColors(
                ContextCompat.getColor(this, R.color.progress_color_1),
                ContextCompat.getColor(this, R.color.progress_color_2),
                ContextCompat.getColor(this, R.color.progress_color_3)
        );
        swipeRefreshLayout.setOnRefreshListener(() -> {
            if (!isNetworkAvailable()) {
                swipeRefreshLayout.setRefreshing(false);
                handleError(ERROR_CONNECT, "No internet connection", webView.getUrl());
                return;
            }
            webView.reload();
        });
    }

    private void resetWebViewState() {
        webView.stopLoading();
        webView.loadUrl("about:blank");
        firstPage = true;
        redirectInProgress = false;
    }

    private void loadInitialPage() {
        if (isNetworkAvailable()) {
            showLoaderWithAnimation();
            webView.setVisibility(View.GONE);
            progressIndicator.setVisibility(View.VISIBLE);
            progressIndicator.setIndeterminate(true);

            timeoutHandler.removeCallbacks(timeoutRunnable);
            timeoutRunnable = () -> {
                if (webView.getProgress() < 100) {
                    handleError(-1, "Connection timed out", LOGIN_URL);
                }
            };
            timeoutHandler.postDelayed(timeoutRunnable, 15000);

            safeLoadUrl(LOGIN_URL);
        } else {
            showErrorView("No internet connection. Please check your network settings and try again.");
        }
    }

    private void safeLoadUrl(String url) {
        String currentUrl = webView.getUrl();
        if (currentUrl != null && currentUrl.equals(url)) {
            return;
        }
        webView.loadUrl(url);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {
        WebSettings webSettings = webView.getSettings();
        webSettings.setJavaScriptEnabled(true);
        webSettings.setDomStorageEnabled(true);
        webSettings.setSupportMultipleWindows(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            webSettings.setForceDark(WebSettings.FORCE_DARK_ON);
        }
        webSettings.setAllowContentAccess(true);

        webView.setBackgroundColor(ContextCompat.getColor(this, R.color.dark_gray));
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);

        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);
        webSettings.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            webSettings.setSafeBrowsingEnabled(false);
        }

        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        webView.setVisibility(View.GONE);
        webView.setWebChromeClient(new CustomWebChromeClient());
        webView.setWebViewClient(new EnhancedWebViewClient());
    }

    private class CustomWebChromeClient extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            if (progressIndicator != null) {
                progressIndicator.setVisibility(View.VISIBLE);
                progressIndicator.setIndeterminate(false);
                progressIndicator.setProgress(newProgress);

                if (newProgress >= 100) {
                    timeoutHandler.removeCallbacks(timeoutRunnable);
                    progressIndicator.animate()
                            .alpha(0f)
                            .setDuration(500)
                            .setListener(new AnimatorListenerAdapter() {
                                @Override
                                public void onAnimationEnd(Animator animation) {
                                    progressIndicator.setVisibility(View.INVISIBLE);
                                    progressIndicator.setAlpha(1f);
                                }
                            })
                            .start();
                    swipeRefreshLayout.setRefreshing(false);
                }
            }
            super.onProgressChanged(view, newProgress);
        }

        @Override
        public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
            WebView newWebView = new WebView(MainActivity.this);
            newWebView.setWebViewClient(new WebViewClient() {
                @Override
                public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    Intent browserIntent = new Intent(Intent.ACTION_VIEW, request.getUrl());
                    startActivity(browserIntent);
                    return true;
                }
            });

            WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
            transport.setWebView(newWebView);
            resultMsg.sendToTarget();
            return true;
        }
    }

    private class EnhancedWebViewClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            String url = request.getUrl().toString();
            if (shouldOpenInternally(url)) {
                return false;
            } else {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                return true;
            }
        }

        private boolean shouldOpenInternally(String url) {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            return host != null && (host.contains("flexstudent.nu.edu.pk") ||
                    host.contains("farhanzafarr9.netlify.app"));
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            super.onPageStarted(view, url, favicon);

            showLoaderWithAnimation();

            view.setAlpha(0f);
            view.setVisibility(View.GONE);

            if (!redirectInProgress) {
                swipeRefreshLayout.setRefreshing(true);
                progressIndicator.setVisibility(View.VISIBLE);
                progressIndicator.setIndeterminate(true);
                progressIndicator.setProgress(0);
            }
            hideErrorViewWithAnimation();
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (view.getContentHeight() == 0) {
                handleError(-1, "Page failed to load", url);
                return;
            }

            if (url.equals(LOGIN_URL) && firstPage) {
                firstPage = false;
                if (isNetworkAvailable()) {
                    redirectInProgress = true;
                    safeLoadUrl(MARKS_URL);
                } else {
                    handleError(-1, "Lost connection during redirect", url);
                }
                return;
            }

            redirectInProgress = false;
            isRetrying = false;

            if (isPageValid(view)) {
                injectScript(view, url, () -> {
                    swipeRefreshLayout.setRefreshing(false);
                    enableFullScreenMode();
                    view.postDelayed(MainActivity.this::revealWebView, 200);
                });
            } else {
                handleError(-1, "Invalid page content", url);
            }
        }

        private boolean isPageValid(WebView view) {
            try {
                String title = view.getTitle();
                String url = view.getUrl();
                return title != null && !title.isEmpty() &&
                        url != null && (url.startsWith(BASE_URL) || url.startsWith("https://farhanzafarr9.netlify.app"));
            } catch (Exception e) {
                return false;
            }
        }

        @Override
        public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
            if (!redirectInProgress) {
                handleError(errorCode, description, failingUrl);
            }
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (request.isForMainFrame() && !redirectInProgress) {
                handleError(error.getErrorCode(), error.getDescription().toString(), request.getUrl().toString());
            }
        }
    }

    private void injectScript(WebView webView, String url, Runnable onComplete) {
        try {
            StringBuilder script = new StringBuilder();
            script.append("document.documentElement.style.opacity = '0';");

            if(!url.contains("farhanzafarr9")) {
                script.append(readAssetFile("bg.js"));
                if(url.contains("Login")){
                    script.append(readAssetFile("log_in.js"));
                }
                else if(url.equals(BASE_URL) || url.contains(BASE_URL + "?dump=")) {
                    script.append(readAssetFile("home.js"));
                }
                else if(url.contains("StudentAttendance")){
                    script.append(readAssetFile("attendance.js"));
                }
                else if(url.contains("StudentMarks")) {
                    script.append(readAssetFile("marks.js"));
                }
                else if(url.contains("Transcript")) {
                    script.append(readAssetFile("transcript.js"));
                }
                else if(url.contains("TentativeStudyPlan")) {
                    script.append(readAssetFile("studyPlan.js"));
                }
                else if(url.contains("CourseWithdraw")) {
                    script.append(readAssetFile("withdraw.js"));
                }
                else if(url.contains("GradeChangeRequest")) {
                    script.append(readAssetFile("withdraw.js"));
                }
                else if(url.contains("CourseFeedback")) {
                    script.append(readAssetFile("feedback.js"));
                }
                else if(url.contains("FeedBackQuestions")) {
                    script.append(readAssetFile("feedbackQuestions.js"));
                }
                else if(url.contains("RetakeRequest")) {
                    script.append(readAssetFile("retake.js"));
                }
                else if(url.contains("ConsolidatedStdFeeReport")){
                    script.append(readAssetFile("feeReport.js"));
                }
                else if(url.contains("Challan")){
                    script.append(readAssetFile("fee.js"));
                }
                else if(url.contains("ChangePassword")){
                    script.append(readAssetFile("password.js"));
                }
                // felt lazier for these last 2
                // it is what it is
                else if(url.contains("GradeReport")){
                    script.append(readAssetFile("feeReport.js"));
                }
                else if(url.contains("StudentPloRpt")){
                    script.append(readAssetFile("feeReport.js"));
                }
                else{
                    script.append(readAssetFile("add_style.js"));
                }
                script.append(readAssetFile("side_nav_style.js"));
                script.append(readAssetFile("visibility_toggle.js"));
            }

            script.append("document.body.classList.add('modified-by-app');");
            script.append("document.documentElement.style.opacity = '1';");

            webView.evaluateJavascript(script.toString(), value -> {
                if (onComplete != null) {
                    runOnUiThread(onComplete);
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Error injecting scripts", e);
            if (onComplete != null) {
                runOnUiThread(onComplete);
            }
        }
    }

    @SuppressLint("SetTextI18n")
    private void handleError(int errorCodeValue, String description, String failingUrl) {
        if (errorView.getVisibility() == View.VISIBLE || isRetrying) {
            return;
        }

        Log.e(TAG, "Handling error: " + errorCodeValue + ", desc: " + description + ", url: " + failingUrl);

        runOnUiThread(() -> {
            timeoutHandler.removeCallbacks(timeoutRunnable);
            webView.stopLoading();

            webView.clearAnimation();
            loaderView.clearAnimation();
            errorView.clearAnimation();
            swipeRefreshLayout.setRefreshing(false);
            progressIndicator.setVisibility(View.INVISIBLE);

            String errorMsg = getErrorMessage(errorCodeValue, description);

            showErrorView(errorMsg);
            errorCode.setText("Error code: " + errorCodeValue);
            errorCode.setVisibility(View.VISIBLE);
        });
    }

    @NonNull
    private String getErrorMessage(int errorCodeValue, String description) {
        if (!isNetworkAvailable()) {
            return "No internet connection. Please check your network and try again.";
        }

        switch (errorCodeValue) {
            case ERROR_HOST_LOOKUP:
            case ERROR_CONNECT:
                return "Could not connect to the server. Please check your internet connection or try again later.";
            case ERROR_TIMEOUT:
                return "The connection timed out. This may be due to a slow network.";
            case ERROR_BAD_URL:
                return "The requested web page could not be found. (Invalid URL)";
            case ERROR_AUTHENTICATION:
                return "There was an authentication issue with the server.";
            case ERROR_UNSUPPORTED_SCHEME:
                return "The app doesn't know how to handle this type of address.";
            case -1: // Custom error code
                if (description.contains("timed out")) {
                    return "The connection timed out. Please check your internet connection.";
                }
                return description; // For custom descriptions like "Invalid page content"
            default:
                String message = "An unexpected error occurred.";
                if (description != null && !description.isEmpty()) {
                    message += "\nDetails: " + description;
                }
                return message;
        }
    }

    private void setupRetryButton() {
        retryButton.setOnClickListener(v -> {
            Log.d(TAG, "Retry button clicked");
            isRetrying = true;
            hideErrorViewWithAnimation();
            resetWebViewState();

            showLoaderWithAnimation();
            progressIndicator.setVisibility(View.VISIBLE);
            progressIndicator.setIndeterminate(true);

            timeoutHandler.removeCallbacks(timeoutRunnable);
            timeoutRunnable = () -> {
                Log.d(TAG, "Retry timeout triggered");
                if (webView.getProgress() < 100) {
                    handleError(-1, "Connection timed out", LOGIN_URL);
                }
            };
            timeoutHandler.postDelayed(timeoutRunnable, 15000);

            new Handler().postDelayed(this::loadInitialPage, 300);
        });
    }

    private void showLoaderWithAnimation() {
        webView.setVisibility(View.GONE);
        hideErrorViewWithAnimation();
        loaderView.setAlpha(0f);
        loaderView.setVisibility(View.VISIBLE);
        loaderView.animate()
                .alpha(1f)
                .setDuration(300)
                .setInterpolator(new AccelerateDecelerateInterpolator())
                .start();
    }

    private void hideLoaderView() {
        if (loaderView.getVisibility() == View.VISIBLE) {
            loaderView.animate()
                    .alpha(0f)
                    .setDuration(200)
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            loaderView.setVisibility(View.GONE);
                        }
                    })
                    .start();
        }
    }

    private void showErrorView(String message) {
        webView.clearAnimation();
        loaderView.clearAnimation();
        errorView.clearAnimation();

        webView.setVisibility(View.GONE);
        loaderView.setVisibility(View.GONE);

        errorMessage.setText(message);
        errorView.setVisibility(View.VISIBLE);
        errorView.setAlpha(1f);
    }

    private void hideErrorViewWithAnimation() {
        if (errorView.getVisibility() == View.VISIBLE) {
            errorView.animate()
                    .alpha(0f)
                    .setDuration(200)
                    .setListener(new AnimatorListenerAdapter() {
                        @Override
                        public void onAnimationEnd(Animator animation) {
                            errorView.setVisibility(View.GONE);
                        }
                    })
                    .start();
        }
    }

    private void revealWebView() {
        hideLoaderView();
        webView.setVisibility(View.VISIBLE);
        webView.setAlpha(0f);
        webView.animate()
                .alpha(1f)
                .setDuration(500)
                .setInterpolator(new AccelerateDecelerateInterpolator())
                .start();
    }

    private String readAssetFile(String fileName) {
        StringBuilder stringBuilder = new StringBuilder();
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(getAssets().open(fileName)));
            String line;
            while ((line = reader.readLine()) != null) {
                stringBuilder.append(line).append("\n");
            }
            reader.close();
        } catch (Exception e) {
            Log.e(TAG, "Error reading asset file: " + fileName, e);
        }
        return stringBuilder.toString();
    }

    @Override
    public void onBackPressed() {
        String currentUrl = webView.getUrl();
        if (webView.canGoBack() && !Objects.equals(currentUrl, LOGIN_URL)) {
            webView.goBack();
        } else {
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setTitle("Exit Application?")
                    .setMessage("Are you sure you want to exit?")
                    .setPositiveButton("Exit", (dialog1, which) -> super.onBackPressed())
                    .setNegativeButton("Cancel", null)
                    .create();

            Objects.requireNonNull(dialog.getWindow()).setBackgroundDrawableResource(R.drawable.dialog_rounded_background);
            dialog.show();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            enableFullScreenMode();
        }
    }

    private void enableFullScreenMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            );
        }
    }

    private boolean isNetworkAvailable() {
        ConnectivityManager connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo activeNetworkInfo = connectivityManager.getActiveNetworkInfo();
        return activeNetworkInfo != null && activeNetworkInfo.isConnected();
    }

    private void checkForUpdate() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        long lastCheckTime = prefs.getLong(PREF_LAST_UPDATE_CHECK, 0);

        if (System.currentTimeMillis() - lastCheckTime < UPDATE_CHECK_INTERVAL) {
            Log.d(TAG, "Skipping update check, not enough time has passed.");
            return;
        }

        new Thread(() -> {
            prefs.edit().putLong(PREF_LAST_UPDATE_CHECK, System.currentTimeMillis()).apply();
            Log.d(TAG, "Starting update check...");

            try {
                PackageInfo PI = getPackageManager().getPackageInfo(getPackageName(), 0);
                String currentVer = PI.versionName;
                Log.d(TAG, "Current app version: " + currentVer);

                URL url = new URL("https://api.github.com/repos/FarhanZafarr-9/Flex_Portal/releases/latest");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);

                int responseCode = conn.getResponseCode();
                Log.d(TAG, "GitHub API response code: " + responseCode);

                if (responseCode != 200) {
                    Log.e(TAG, "GitHub API request failed with code: " + responseCode);
                    return;
                }

                BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder SB = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    SB.append(line);
                }
                reader.close();

                String jsonResponse = SB.toString();
                JSONObject J = new JSONObject(jsonResponse);
                String tagName = J.getString("tag_name");
                String latestVer = tagName.replace("v", "");
                String body = J.getString("body");

                if (!J.has("assets") || J.getJSONArray("assets").length() == 0) {
                    Log.e(TAG, "No assets found in the release");
                    return;
                }

                JSONObject asset = J.getJSONArray("assets").getJSONObject(0);
                String DURL = asset.getString("browser_download_url");
                int sizeMB = asset.getInt("size") / (1024 * 1024);

                boolean isNewer = isNewerVersion(currentVer, latestVer);
                boolean showAsNotesOnly = !isNewer && shouldShowUpdateDialog(latestVer);

                if (isNewer || showAsNotesOnly) {
                    new Handler(Looper.getMainLooper()).post(() -> {
                        DialogHelper dialogHelper = new DialogHelper(MainActivity.this);
                        dialogHelper.showUpdateDialog(latestVer, sizeMB, body, DURL, !isNewer);

                        if (!isNewer) {
                            markVersionShown(latestVer);
                        }
                    });
                }

            } catch (Exception E) {
                Log.e(TAG, "Update check failed", E);
                runOnUiThread(() -> Toast.makeText(MainActivity.this, "Failed to check for updates", Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private boolean isNewerVersion(String current, String latest) {
        //Log.d(TAG, "=== VERSION COMPARISON DEBUG ===");
        //Log.d(TAG, "Comparing versions - Current: '" + current + "', Latest: '" + latest + "'");

        // Handle null or empty versions
        if (current == null || latest == null) {
            //Log.e(TAG, "One of the versions is null - Current: " + current + ", Latest: " + latest);
            return false;
        }

        if (current.trim().isEmpty() || latest.trim().isEmpty()) {
            //Log.e(TAG, "One of the versions is empty - Current: '" + current + "', Latest: '" + latest + "'");
            return false;
        }

        // Remove any whitespace
        current = current.trim();
        latest = latest.trim();

        // Check for exact match first
        if (current.equals(latest)) {
            //Log.d(TAG, "Versions are identical");
            return false;
        }

        String[] currentParts = current.split("\\.");
        String[] latestParts = latest.split("\\.");

       // Log.d(TAG, "Current parts: " + java.util.Arrays.toString(currentParts));
        //Log.d(TAG, "Latest parts: " + java.util.Arrays.toString(latestParts));

        int maxLength = Math.max(currentParts.length, latestParts.length);

        for (int i = 0; i < maxLength; i++) {
            int currentNum = 0;
            int latestNum = 0;

            // Get current version part (default to 0 if not present)
            if (i < currentParts.length) {
                try {
                    currentNum = Integer.parseInt(currentParts[i].trim());
                } catch (NumberFormatException e) {
                    Log.e(TAG, "Error parsing current version part " + i + ": " + currentParts[i]);
                    return false;
                }
            }

            // Get latest version part (default to 0 if not present)
            if (i < latestParts.length) {
                try {
                    latestNum = Integer.parseInt(latestParts[i].trim());
                } catch (NumberFormatException e) {
                    Log.e(TAG, "Error parsing latest version part " + i + ": " + latestParts[i]);
                    return false;
                }
            }

            Log.d(TAG, "Comparing part " + i + ": " + currentNum + " vs " + latestNum);

            if (latestNum > currentNum) {
                //Log.d(TAG, "Latest version is newer at part " + i);
                return true;
            }
            if (latestNum < currentNum) {
                //Log.d(TAG, "Current version is newer at part " + i);
                return false;
            }
        }

        Log.d(TAG, "Versions are equal after full comparison");
        return false;
    }

    boolean hasStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        } else {
            return ContextCompat.checkSelfPermission(this,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
    }

    void requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivityForResult(intent, MANAGE_STORAGE_CODE);
            } catch (Exception e) {
                Intent intent = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                startActivityForResult(intent, MANAGE_STORAGE_CODE);
            }
        } else {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    STORAGE_PERMISSION_CODE);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == MANAGE_STORAGE_CODE) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (Environment.isExternalStorageManager()) {
                    // Permission granted, proceed with download
                    loadInitialPage();
                } else {
                    Toast.makeText(this, "Storage permission denied", Toast.LENGTH_SHORT).show();
                }
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == STORAGE_PERMISSION_CODE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                // Permission granted, proceed with download
                loadInitialPage();
            } else {
                Toast.makeText(this, "Storage permission denied", Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onDestroy() {
        timeoutHandler.removeCallbacksAndMessages(null);
        webView.stopLoading();
        webView.clearHistory();
        webView.destroy();
        super.onDestroy();
    }
}
