package com.privacychat.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.content.Intent;
import android.net.Uri;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.util.Base64;
import android.widget.*;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import org.json.*;

public class MainActivity extends Activity {
    private LinearLayout root;
    private TextView status;
    private TextView roomPresence;
    private final ExecutorService queue = Executors.newSingleThreadExecutor();
    private final Handler timer = new Handler(android.os.Looper.getMainLooper());
    static final String DEVICE_REGISTERED = "privacy_chat_device_registered";
    private SessionVault vault;
    private OfflineStore offlineStore;
    private JSONObject session;
    private boolean paymentReturnPending, paymentConfirmationPending;
    private int paymentCheckCount;
    private final Runnable paymentConfirmationPoll = this::pollPaymentConfirmation;
    private final Runnable offlineSync = this::syncIfConnected;
    private final Runnable adminPaymentPoll = this::pollAdminPayments;
    private int screen;
    private String currentPageTitle = "";
    private boolean pinkUserDashboard;
    private boolean busy, foreground, owner, unlocked, settingSecrets;
    private JSONObject photoRoom;
    private Uri deferredPhoto, deferredBackup;
    private JSONObject deferredPhotoRoom;
    private boolean trialAttempted;
    private Uri pendingPaymentProof;
    private String paymentProofRequestId;
    private final java.util.Set<String> knownAdminPendingIds = new java.util.HashSet<>();
    private boolean adminPaymentBaselineReady;
    private boolean adminPaymentCheckRunning;
    private TextView adminPaymentStatus;
    private TextView adminRegisteredValue, adminActiveValue, adminExpiredValue, adminCollectionValue;
    private String accessState;
    private JSONObject activeRoom;
    private LinearLayout messageList;
    private ScrollView pageScroll;
    private long newestMessage;
    private final java.util.Set<Long> renderedMessageIds = new java.util.HashSet<>();
    private int unlockGeneration;
    private final Runnable messagePoll = this::pollMessages;
    private final Runnable presencePoll = this::pollPresence;
    private final Runnable accessCheck = this::checkAccess;
    private final Runnable lockTimer = this::lock;
    interface Work { Object run() throws Exception; }
    interface Done { void accept(Object value) throws Exception; }

    @Override public void onCreate(Bundle b) {
        super.onCreate(null);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setStatusBarColor(0xff180915);
        getWindow().setNavigationBarColor(0xff180915);
        vault = new SessionVault(this);
        offlineStore = new OfflineStore(this);
        paymentReturnPending = isPaymentReturn(getIntent());
        try { session = vault.load(); } catch(Exception e) { login(); status.setText("Saved session unavailable. Sign in again."); return; }
        if (session != null && !session.optBoolean(DEVICE_REGISTERED)) {
            vault.clear();
            session = null;
            login();
            status.setText("Sign in again to verify this device.");
        } else if (session == null) {
            login();
        } else {
            lock();
        }
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (isPaymentReturn(intent)) {
            paymentReturnPending = true;
            if (owner) home();
        }
    }
    private static boolean isPaymentReturn(Intent intent) {
        Uri data = intent == null ? null : intent.getData();
        return data != null && "privacychat".equals(data.getScheme())
                && "payment-complete".equals(data.getHost());
    }
    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        refreshSecretSetup();
        if (owner) {
            scheduleAccessCheck();
            scheduleMessagePoll(1000);
            scheduleAdminPaymentPoll(1000);
            timer.removeCallbacks(offlineSync);
            timer.postDelayed(offlineSync, 1000);
        }
    }

    private void refreshSecretSetup() {
        if (settingSecrets && !isDestroyed() && session != null
                && new SecretStore(this, uid()).usesPins()) {
            lock();
        }
    }
    @Override protected void onPause(){
        foreground=false;
        if (session != null && (unlocked || (busy && !settingSecrets))) lock();
        super.onPause();
    }
    @Override protected void onDestroy(){timer.removeCallbacksAndMessages(null);queue.shutdown();super.onDestroy();}
    @Override public void onUserInteraction(){super.onUserInteraction();armTimer();}
    private void armTimer(){timer.removeCallbacks(lockTimer);}
    @Override public void onBackPressed(){
        if (unlocked) {
            if (!"private chate".equals(currentPageTitle) && !"Privacy Chat".equals(currentPageTitle)) {
                if (owner) home(); else modelPhotoScreen();
                return;
            }
            lock();
            return;
        }
        super.onBackPressed();
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private void page(String title){
        pinkUserDashboard = false;
        currentPageTitle = title;
        timer.removeCallbacks(messagePoll);timer.removeCallbacks(presencePoll);activeRoom=null;messageList=null;roomPresence=null;
        screen++;busy=false;settingSecrets=false;
        ScrollView scroll=new ScrollView(this);pageScroll=scroll;
        scroll.setFillViewport(true);
        scroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xff360f2b, 0xff180915, 0xff180915}));
        root=new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(16),dp(12),dp(16),dp(20));
        scroll.addView(root);setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});scroll.requestApplyInsets();
        TextView heading=label(title);heading.setTextSize(27);heading.setTypeface(Typeface.DEFAULT_BOLD);heading.setTextColor(0xffffedf7);status=label("");
        status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
    }
    private TextView label(String text){TextView v=new TextView(this);v.setText(text);v.setTextColor(0xfff7d9ea);root.addView(v);return v;}
    private GradientDrawable panel(int fill, int border, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        if (border != 0) shape.setStroke(dp(1), border);
        return shape;
    }

    private EditText field(String hint, int type) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setInputType(type);
        input.setSaveEnabled(false);
        input.setTextColor(0xffffedf7);
        input.setHintTextColor(0xffd7a6c1);
        input.setMinHeight(dp(52));
        input.setPadding(dp(14), dp(8), dp(14), dp(8));
        input.setBackground(panel(0xff311327, 0xff743453, 14));
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.bottomMargin = dp(10);
        root.addView(input, layout);
        return input;
    }

    private void button(String title, Runnable action) {
        dashboardButton(root, title, false, action);
    }

    private void portrait(String title, int height) {
        FrameLayout hero = new FrameLayout(this);
        hero.setBackground(panel(0xff3c1632, 0, 20));
        hero.setClipToOutline(true);
        ImageView photo = new ImageView(this);
        photo.setImageResource(R.drawable.chat_portrait);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photo.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        hero.addView(photo, new FrameLayout.LayoutParams(-1, -1));
        android.view.View shade = new android.view.View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xee210c20, 0x55210c20, 0x00210c20}));
        hero.addView(shade, new FrameLayout.LayoutParams(-1, -1));
        TextView titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(0xffffedf7);
        titleView.setTextSize(29);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setPadding(dp(18), 0, dp(8), 0);
        hero.addView(titleView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.START | Gravity.CENTER_VERTICAL));
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, dp(height));
        layout.setMargins(0, dp(8), 0, dp(16));
        root.addView(hero, layout);
    }
    private void task(Work work,Done done){
        if(busy||isFinishing()||isDestroyed()||queue.isShutdown())return;
        busy=true;status.setText("Working…");int version=screen;
        try{
            boolean submitted = executeBackground(()->{try{Object out=work.run();runOnUiThread(()->{
                if(screen!=version||isDestroyed())return;busy=false;status.setText("");
                try{done.accept(out);}catch(Exception e){error(e);}
            });}catch(Exception e){runOnUiThread(()->{if(screen==version&&!isDestroyed()){busy=false;error(e);}});}});
            if (!submitted) {
                busy=false;
                if(!isFinishing()&&!isDestroyed())status.setText("App is closing. Reopen it and try again.");
            }
        }catch(RejectedExecutionException e){
            busy=false;
            if(!isFinishing()&&!isDestroyed())status.setText("App is closing. Reopen it and try again.");
        }
    }
    private void error(Exception e){
        if(e instanceof CloudPurchase.InactiveDeviceException)logout();
        status.setText(e.getMessage()==null?"Request failed. Try again.":e.getMessage());}
    private static JSONObject args(Object... pairs)throws JSONException{JSONObject o=new JSONObject();for(int i=0;i<pairs.length;i+=2)o.put((String)pairs[i],pairs[i+1]);return o;}
    private String uid(){return session.optJSONObject("user").optString("id");}
    private void login(){
        owner=false;unlocked=false;
        if (!isAdminApp()) {
            lightEntryPage();
            root.removeView(status);
            portrait("Privacy Chat", 184);
            View cover = root.getChildAt(root.getChildCount() - 1);
            LinearLayout.LayoutParams layout = (LinearLayout.LayoutParams) cover.getLayoutParams();
            layout.weight = 1;
            cover.setLayoutParams(layout);
            root.addView(status);
            dashboardButton(root, "Sign in", true, () -> userAccountForm("", false));
            dashboardButton(root, "New User", false, () -> userAccountForm("", true));
            return;
        }
        page("private chate");
        portrait("Welcome", 184);
        EditText email=field("Email",33),password=field("Account password",129);
        dashboardButton(root, "Sign in", true, () -> authenticate(email,password,null));
    }

    private void lightEntryPage() {
        page("private chate");
        root.removeViewAt(0);
        pageScroll.setBackgroundColor(0xfffff1f7);
        status.setTextColor(0xff792349);
    }

    private EditText lightEntryField(EditText input) {
        input.setTextColor(0xff391629);
        input.setHintTextColor(0xff78435e);
        input.setBackground(panel(0xfffffafd, 0xffce8eac, 8));
        return input;
    }

    private void userEntry(SecretStore secrets) {
        lightEntryPage();
        root.removeView(status);
        LinearLayout header = dashboardRow();
        header.setGravity(Gravity.END);
        Button newUser = new Button(this);
        newUser.setText("New User");
        newUser.setAllCaps(false);
        newUser.setTextColor(0xff63183b);
        newUser.setBackground(panel(0xfffbe0ee, 0xffcc8ba9, 8));
        header.addView(newUser, new LinearLayout.LayoutParams(dp(104), dp(48)));
        newUser.setOnClickListener(v -> {
            if (secrets == null) {
                userAccountForm("", true);
                return;
            }
            new AlertDialog.Builder(this)
                    .setMessage("Sign out of this account to create a new one?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Sign out", (dialog, choice) -> {
                        logout();
                        userAccountForm("", true);
                    }).show();
        });
        portrait("Privacy Chat", 184);
        View cover = root.getChildAt(root.getChildCount() - 1);
        LinearLayout.LayoutParams coverLayout = (LinearLayout.LayoutParams) cover.getLayoutParams();
        coverLayout.weight = 1;
        cover.setLayoutParams(coverLayout);
        EditText username = lightEntryField(field("User name", 33));
        EditText pin = lightEntryField(pinField("4-digit password"));
        root.addView(status);
        if (secrets == null) {
            pin.setEnabled(false);
            status.setText("Sign in once to set up the PINs on this phone.");
            dashboardButton(root, "Sign in", true,
                    () -> userAccountForm(username.getText().toString().trim(), false));
            return;
        }
        username.setText(session.optJSONObject("user").optString("email"));
        username.setFocusable(false);
        username.setCursorVisible(false);
        dashboardButton(root, "Unlock", true, () -> {
            if (pin.length() != 4) {
                status.setText("Enter exactly four digits.");
                return;
            }
            unlockWithField(secrets, pin);
        });
        dashboardButton(root, "Sign out", true, this::logout);
    }

    private void userAccountForm(String address, boolean signup) {
        lightEntryPage();
        status.setText(signup ? "Create account" : "Account sign-in");
        EditText fullName = signup ? lightEntryField(field("Full name", 97)) : null;
        EditText email = lightEntryField(field("Email", 33));
        email.setText(address);
        EditText password = lightEntryField(field("Account password", 129));
        dashboardButton(root, signup ? "Create account" : "Sign in", true,
                () -> authenticate(email, password, fullName));
        dashboardButton(root, "Back", true, this::login);
        dashboardButton(root, "Privacy policy", true, this::openPrivacyPolicy);
    }

    private void unlockWithField(SecretStore secrets, EditText input) {
        if (secrets.retryDelay() > 0) {
            status.setText("Try again in 30 seconds.");
            return;
        }
        char[] pin = input.getText().toString().toCharArray();
        input.setText("");
        task(() -> secrets.unlock(pin), result -> {
            int mode = (Integer) result;
            if (mode == 0) {
                status.setText("Incorrect password");
            } else if (mode == 1 && !secrets.usesPins()) {
                setupPins(secrets, true);
            } else {
                owner = mode == 1;
                unlocked = true;
                armTimer();
                if (owner) home();
                else {
                    clearAttachments();
                    modelPhotoScreen();
                }
            }
        });
    }

    private boolean isPlayUserBuild() { return "com.ktechclappia.privacychat".equals(getPackageName()); }
    private boolean isAdminApp() { return getPackageName().startsWith("com.privacychat.admin"); }
    private void authenticate(EditText email,EditText password,EditText fullName){
        String name = fullName == null ? "" : fullName.getText().toString().trim();
        if (fullName != null && (name.length() < 2 || name.length() > 80)) {
            status.setText("Enter your full name (2–80 characters).");
            fullName.requestFocus();
            return;
        }
        String address = email.getText().toString().trim();
        String pass = password.getText().toString();
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(address).matches()) {
            status.setText("Enter a valid email address.");
            email.requestFocus();
            return;
        }
        if (pass.isEmpty()) {
            status.setText("Enter your account password.");
            password.requestFocus();
            return;
        }
        password.setText("");
        task(()->{
            JSONObject result = fullName == null ? authenticateAccount(address, pass, false)
                    : CloudAuth.signup(address, pass, name);
            if (!result.optString("refresh_token").isEmpty()) {
                try {
                    registerDevice(result.getString("access_token"));
                } catch (Exception cause) {
                    throw new Exception("Device registration failed. Check your connection and sign in again.", cause);
                }
                result.put(DEVICE_REGISTERED, true);
            }
            return result;
        },value->{
            JSONObject result=(JSONObject)value;if(!result.optBoolean(DEVICE_REGISTERED)){status.setText("Open the confirmation email, then sign in.");return;}
            synchronized(this){vault.save(result);session=result;} lock();
        });
    }
    protected JSONObject authenticateAccount(String email, String password, boolean signup) throws Exception {
        return signup ? CloudAuth.signup(email, password) : CloudAuth.login(email, password);
    }

    protected void registerDevice(String accessToken) throws Exception {
        DeviceRegistry.register(getApplicationContext(), accessToken);
    }

    private synchronized String token() throws Exception {
        if(session==null)throw new Exception("Sign in required");
        if(session.optLong("expires_at")<System.currentTimeMillis()/1000+90){
            JSONObject fresh=CloudAuth.request("/auth/v1/token?grant_type=refresh_token",args("refresh_token",session.getString("refresh_token")));
            fresh.put(DEVICE_REGISTERED, session.getBoolean(DEVICE_REGISTERED));
            vault.save(fresh);session=fresh;
        }
        return session.getString("access_token");
    }
    private void logout(){
        String accessToken;
        synchronized(this){accessToken=session==null?"":session.optString("access_token");vault.clear();session=null;}
        if(!accessToken.isEmpty())executeBackground(()->{try{
            CloudPurchase.request("/auth/v1/logout?scope=local",accessToken,new JSONObject());
        }catch(Exception ignored){ /* The device session was already cleared. */ }});
        clearAttachments();cancelAccessChecks();timer.removeCallbacks(lockTimer);login();
    }
    private void clearAttachments(){
        photoRoom=null;
        deferredPhoto=null;
        deferredPhotoRoom=null;
        deferredBackup=null;
        pendingPaymentProof=null;
        paymentProofRequestId=null;
    }
    private EditText pinField(String hint) {
        EditText input = field(hint, android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4)});
        return input;
    }

    private void setupPins(SecretStore secrets, boolean upgrade) {
        page("Set your two PINs");
        settingSecrets = true;
        EditText full = pinField("Full chat PIN · 4 digits");
        EditText restricted = pinField("Second PIN · 4 digits");
        button("Save PINs", () -> {
            char[] a = full.getText().toString().toCharArray();
            char[] b = restricted.getText().toString().toCharArray();
            full.setText("");
            restricted.setText("");
            task(() -> {
                secrets.configure(a, b, upgrade);
                runOnUiThread(this::refreshSecretSetup);
                return null;
            }, ignored -> {});
        });
        button("Sign out", this::logout);
    }

    private void lock(){
        trialAttempted=false;
        owner=false;unlocked=false;cancelAccessChecks();timer.removeCallbacks(lockTimer);if(session==null){login();return;}
        SecretStore secrets=new SecretStore(this,uid());
        if(!secrets.configured()){
            setupPins(secrets, false);
            return;
        }
        if (!isAdminApp() && secrets.usesPins()) {
            lightEntryPage();
            portrait("Privacy Chat", 184);
            EditText input = lightEntryField(pinField("4-digit password"));
            dashboardButton(root, "Unlock", true, () -> unlockWithField(secrets, input));
            dashboardButton(root, "Forgot PIN", false, () -> recoverLocalPins(secrets));
            dashboardButton(root, "Sign out", false, this::logout);
            return;
        }
        page("private chate");
        portrait("Unlock chats", 184);
        EditText input = secrets.usesPins() ? pinField("Secret PIN") : field("Secret password", 129);
        dashboardButton(root, "Unlock", true, () -> unlockWithField(secrets, input));
        button("Sign out",this::logout);
    }
    private void recoverLocalPins(SecretStore secrets) {
        if(session==null || unlocked) return;
        final String userId=uid();
        final String email=session.optJSONObject("user").optString("email","");
        lightEntryPage();
        if(email.isEmpty()){
            status.setText("Account email unavailable. Sign out and sign in again.");
            button("Back",this::lock);return;
        }
        status.setText("Recover chat PINs using your existing account password. No PIN is reset without fresh account authentication.");
        EditText accountPassword=lightEntryField(field("Account password",129));
        EditText full=lightEntryField(pinField("New full chat PIN"));
        EditText restricted=lightEntryField(pinField("New second PIN"));
        button("Verify account and replace PINs", () -> {
            if(busy)return;
            final String password=accountPassword.getText().toString();
            final char[] a=full.getText().toString().toCharArray();
            final char[] b=restricted.getText().toString().toCharArray();
            accountPassword.setText("");full.setText("");restricted.setText("");
            task(() -> {
                try {
                    if(password.isEmpty()||!new String(a).matches("[0-9]{4}")||!new String(b).matches("[0-9]{4}")||java.util.Arrays.equals(a,b))
                        throw new Exception("Enter your account password and two different four-digit PINs.");
                    JSONObject fresh=authenticateAccount(email,password,false);
                    JSONObject account=fresh.optJSONObject("user");
                    if(account==null||!userId.equals(account.optString("id"))||
                            fresh.optString("access_token").isEmpty()||fresh.optString("refresh_token").isEmpty())
                        throw new Exception("Account verification failed. No PIN was changed.");
                    synchronized(this){
                        if(session==null||!userId.equals(uid()))throw new Exception("Account changed. Try again.");
                        registerDevice(fresh.getString("access_token"));
                        fresh.put(DEVICE_REGISTERED,true);
                        vault.save(fresh);session=fresh;
                        secrets.replaceAfterReauthentication(a,b);
                    }
                    return null;
                } finally {
                    java.util.Arrays.fill(a,'\0');java.util.Arrays.fill(b,'\0');
                }
            }, ignored -> lock());
        });
        button("Cancel",this::lock);
    }

    private void modelPhotoScreen() {
        page("private chate");
        pageScroll.setBackgroundColor(0xffffe4ef);
        ((TextView) root.getChildAt(0)).setVisibility(View.GONE);
        status.setVisibility(View.GONE);
        ImageView photo = new ImageView(this);
        photo.setImageResource(R.drawable.chat_portrait);
        photo.setContentDescription("Model photo");
        photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(photo, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout navigation = dashboardRow();
        dashboardButton(navigation, "Lock", false, this::lock);
        dashboardButton(navigation, "Sign out", false, this::logout);
    }

    private boolean online() {
        try {
            android.net.ConnectivityManager manager = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (manager == null || android.os.Build.VERSION.SDK_INT < 23) return false;
            android.net.Network network = manager.getActiveNetwork();
            android.net.NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            return caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (Exception ignored) { return false; }
    }
    protected Object rpc(String op,JSONObject input)throws Exception{
        String user = uid();
        if (!online()) {
            if ("access".equals(op)) return offlineStore.cachedAccess(user);
            if ("rooms".equals(op)) return offlineStore.cachedRooms(user);
            if ("messages".equals(op)) {
                Long before = input.isNull("before") ? null : input.optLong("before");
                return offlineStore.cachedMessages(user, input.optString("room"), before);
            }
            if ("photo".equals(op)) return offlineStore.cachedPhoto(user,
                    input.optString("room"), input.optString("id"));
            if ("send".equals(op)) {
                if (!offlineStore.hasFreshActiveAccess(user))
                    throw new java.io.IOException("Connect to the internet to verify your active subscription before sending.");
                String email = session.optJSONObject("user").optString("email", "");
                offlineStore.enqueue(user, email, input);
                return new JSONObject().put("queued", true);
            }
            throw new java.io.IOException("This action needs an internet connection.");
        }
        String result = CloudPurchase.request("/rest/v1/rpc/privacy_chat_action",token(),args("op",op,"args",input));
        Object value = new JSONTokener(result).nextValue();
        if ("access".equals(op) && value instanceof JSONObject) {
            offlineStore.saveAccess(user, (JSONObject) value);
        } else if ("rooms".equals(op) && value instanceof JSONArray) {
            offlineStore.saveRooms(user, (JSONArray) value);
        } else if ("messages".equals(op) && value instanceof JSONArray) {
            Long before = input.isNull("before") ? null : input.optLong("before");
            offlineStore.saveMessages(user, input.optString("room"), (JSONArray) value, before);
        } else if ("delete_for_me".equals(op) || "delete_for_everyone".equals(op)) {
            offlineStore.deleteCachedMessage(user, input.optString("room"), input.optString("id"));
        } else if ("photo".equals(op) && value instanceof String) {
            offlineStore.savePhoto(user, input.optString("room"), input.optString("id"), (String) value);
        } else if ("send".equals(op)) {
            offlineStore.removePending(input.optString("client_id"));
        }
        return value;
    }
    private boolean executeBackground(Runnable work) {
        if (isDestroyed() || queue.isShutdown()) return false;
        try {
            queue.execute(work);
            return true;
        } catch (RejectedExecutionException ignored) {
            return false;
        }
    }
    private void syncIfConnected() {
        if (!owner || !foreground || isDestroyed()) return;
        if (!online() || busy) {
            timer.postDelayed(offlineSync, 15000);
            return;
        }
        executeBackground(() -> {
            try { syncOutbox(); } catch (Exception ignored) { }
            timer.postDelayed(offlineSync, 15000);
        });
    }
    private void pollPaymentConfirmation() {
        if (!paymentConfirmationPending || !owner || !foreground) return;
        if (!online()) { timer.postDelayed(paymentConfirmationPoll, 5000); return; }
        if (paymentCheckCount++ >= 24) {
            paymentConfirmationPending = false;
            if (status != null) status.setText("Payment verification is taking longer. Use Refresh access; do not pay again until the payment status is checked.");
            return;
        }
        executeBackground(() -> {
            try {
                JSONObject access = (JSONObject) rpc("access", new JSONObject());
                runOnUiThread(() -> {
                    if (isDestroyed() || !owner) return;
                    if (access.optBoolean("active")) home();
                    else timer.postDelayed(paymentConfirmationPoll, 5000);
                });
            } catch (Exception ignored) {
                timer.postDelayed(paymentConfirmationPoll, 5000);
            }
        });
    }
    private void syncOutbox() throws Exception {
        if (!online() || session == null) return;
        JSONArray pending = offlineStore.pending(uid());
        for (int i = 0; i < pending.length(); i++) {
            JSONObject message = pending.getJSONObject(i);
            try {
                JSONObject request = new JSONObject(message.toString());
                request.remove("_local_email");
                rpc("send", request);
            } catch (Exception interrupted) { break; }
        }
    }
    private void call(String op,Done done,Object... pairs){task(()->rpc(op,args(pairs)),done);}
    private void cancelAccessChecks(){
        unlockGeneration++;accessState=null;timer.removeCallbacks(accessCheck);
    }
    private static String accessState(JSONObject a){
        return a.optBoolean("enabled",true)+":"+a.optBoolean("active")+":"+a.optBoolean("admin")+":"+a.optBoolean("free_testing")+":"+a.optString("end")+":"+a.optString("payment");
    }
    private void scheduleAccessCheck(){
        timer.removeCallbacks(accessCheck);
        if(owner&&foreground)timer.postDelayed(accessCheck,15000);
    }
    private void checkAccess(){
        if(!owner||!foreground)return;
        final int generation=unlockGeneration;
        executeBackground(()->{
            try{
                JSONObject a=(JSONObject)rpc("access",new JSONObject());
                runOnUiThread(()->{
                    if(generation!=unlockGeneration||!owner||!foreground||isDestroyed())return;
                    if(!accessState(a).equals(accessState))home();else scheduleAccessCheck();
                });
            }catch(Exception e){runOnUiThread(()->{
                if(generation==unlockGeneration && owner && foreground && !isDestroyed()){
                    if(e instanceof CloudPurchase.InactiveDeviceException) error(e);
                    else if (offlineStore.hasFreshActiveAccess(uid())) {
                        if (status != null) status.setText("Offline mode · saved chats available; pending messages sync when connected.");
                        scheduleAccessCheck();
                    } else {
                        if (status != null) status.setText("Connection interrupted. Saved offline access is unavailable.");
                        scheduleAccessCheck();
                    }
                }
            });}
        });
    }
    private void dashboardSection(String title) {
        TextView heading = label(title);
        heading.setTextSize(19);
        heading.setTextColor(0xffffb2d8);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setPadding(0, dp(18), 0, dp(6));
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
    }

    private void dashboardButton(LinearLayout container, String title, boolean primary, Runnable action) {
        Button control = new Button(this);
        control.setAllCaps(false);
        control.setText(title);
        control.setTextSize(14);
        control.setMinHeight(dp(48));
        control.setPadding(dp(10), dp(8), dp(10), dp(8));
        control.setTextColor(0xffffedf7);
        control.setTypeface(Typeface.DEFAULT_BOLD);
        control.setElevation(0);
        control.setStateListAnimator(null);
        GradientDrawable surface = pinkUserDashboard
                ? panel(primary ? 0xffa91d68 : 0xff251322,
                        primary ? 0xfff05aad : 0xff713954, 14)
                : panel(primary ? 0xffa42062 : 0xff35162c,
                        primary ? 0xffd2478d : 0xff69334f, 14);
        if (primary) {
            surface.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
            surface.setColors(pinkUserDashboard ? new int[]{0xff9b1c66, 0xffcc348b}
                    : new int[]{0xff931653, 0xffb4276d});
        }
        control.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x55ff95cb), surface, null));
        boolean horizontal = container.getOrientation() == LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(
                horizontal ? 0 : LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, horizontal ? 1f : 0f);
        layout.setMargins(horizontal && container.getChildCount() > 0 ? dp(8) : 0, 0, 0, dp(8));
        container.addView(control, layout);
        control.setOnClickListener(view -> { if (!busy) action.run(); });
    }

    private LinearLayout dashboardRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(row);
        return row;
    }

    private void conversationCard(LinearLayout list, JSONObject room) {
        String title = room.optString("title", "Chat");
        boolean group = "group".equalsIgnoreCase(room.optString("kind"));
        LinearLayout row = new LinearLayout(this);
        list.addView(row);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(panel(0xff211220, 0xff6f3457, 16));
        row.setPadding(dp(12), dp(4), dp(8), dp(4));
        LinearLayout.LayoutParams rowLayout = (LinearLayout.LayoutParams) row.getLayoutParams();
        rowLayout.bottomMargin = dp(8);

        TextView avatar = new TextView(this);
        String initial = title.trim();
        avatar.setText(initial.isEmpty() ? "?" : initial.substring(0,
                Character.charCount(initial.codePointAt(0))).toUpperCase(java.util.Locale.ROOT));
        avatar.setGravity(Gravity.CENTER);
        avatar.setTextSize(17);
        avatar.setTypeface(Typeface.DEFAULT_BOLD);
        avatar.setTextColor(0xffffe8f5);
        avatar.setBackground(panel(group ? 0xff9f246c : 0xff70204f, 0xffd64e9e, 21));
        avatar.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(avatar, new LinearLayout.LayoutParams(dp(42), dp(42)));

        Button open = new Button(this);
        open.setAllCaps(false);
        android.text.SpannableString caption = new android.text.SpannableString(
                title + "\n" + (group ? "Group chat" : "Direct chat"));
        caption.setSpan(new android.text.style.RelativeSizeSpan(0.78f), title.length() + 1,
                caption.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        open.setText(caption);
        open.setTextSize(16);
        open.setTextColor(0xffffeaf5);
        open.setMinHeight(dp(54));
        open.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        open.setPadding(dp(12), dp(8), dp(12), dp(8));
        open.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33ff95cb), null,
                panel(0xff2a1828, 0, 12)));
        row.addView(open, new LinearLayout.LayoutParams(0, -2, 1));
        TextView availability = new TextView(this);
        availability.setText("✓ Available");
        availability.setTextColor(0xff9ae3b9);
        availability.setTextSize(12);
        availability.setPadding(dp(6), 0, dp(4), 0);
        row.addView(availability);
        Runnable openChat = () -> { if (!busy) thread(room, null); };
        row.setOnClickListener(view -> openChat.run());
        open.setOnClickListener(view -> openChat.run());
    }

    private void showConversationSearch(JSONArray conversations) {
        if (conversations.length() == 0) {
            label("No conversations yet");
            label("Start a private conversation or create a group to see chats here.");
            return;
        }

        EditText search = field("Search chats", android.text.InputType.TYPE_CLASS_TEXT);
        search.setSingleLine(true);
        search.setTextColor(0xffffedf7);
        search.setHintTextColor(0xffbd90ac);
        search.setBackground(panel(0xff1d111f, 0xff66324e, 14));
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        TextView empty = new TextView(this);
        empty.setText("No matching chats");
        empty.setTextColor(0xffffe9f3);
        empty.setPadding(0, dp(8), 0, dp(12));
        root.addView(empty);

        Runnable filter = () -> {
            String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            list.removeAllViews();
            for (int index = 0; index < conversations.length(); index++) {
                JSONObject room = conversations.optJSONObject(index);
                if (room != null && room.optString("title", "Chat")
                        .toLowerCase(Locale.ROOT).contains(query)) {
                    conversationCard(list, room);
                }
            }
            empty.setVisibility(list.getChildCount() == 0 ? View.VISIBLE : View.GONE);
        };
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                filter.run();
            }
            @Override public void afterTextChanged(android.text.Editable text) {}
        });
        filter.run();
    }

    private void home() {
        if (!owner) return;
        page("Privacy Chat");
        pinkUserDashboard = true;
        pageScroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xff09070c, 0xff170b18, 0xff0b080e}));
        timer.removeCallbacks(offlineSync);
        timer.postDelayed(offlineSync, 1000);
        LinearLayout hero = dashboardRow();
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setPadding(dp(16), dp(16), dp(16), dp(16));
        hero.setBackground(panel(0xff1d0e1d, 0xff8b3c68, 22));
        LinearLayout.LayoutParams heroLayout = (LinearLayout.LayoutParams) hero.getLayoutParams();
        heroLayout.bottomMargin = dp(12);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.privacy_chat_icon);
        logo.setBackground(panel(0xff261226, 0xffa83c79, 16));
        logo.setClipToOutline(true);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        hero.addView(logo, new LinearLayout.LayoutParams(dp(58), dp(58)));

        LinearLayout heroCopy = new LinearLayout(this);
        heroCopy.setOrientation(LinearLayout.VERTICAL);
        heroCopy.setPadding(dp(14), 0, 0, 0);
        hero.addView(heroCopy, new LinearLayout.LayoutParams(0, -2, 1));
        TextView chatsTitle = new TextView(this);
        chatsTitle.setText("Privacy Chat");
        chatsTitle.setTextColor(0xffffe8f4);
        chatsTitle.setTypeface(Typeface.DEFAULT_BOLD);
        chatsTitle.setTextSize(24);
        heroCopy.addView(chatsTitle);
        TextView tagline = new TextView(this);
        tagline.setText("Your chats. Your space.");
        tagline.setTextColor(0xffff8fc9);
        tagline.setTextSize(13);
        heroCopy.addView(tagline);
        LinearLayout navigation = dashboardRow();
        dashboardButton(navigation, "My account", false, this::account);
        dashboardButton(navigation, "Refresh", false, this::home);
        dashboardButton(navigation, "Lock", false, this::lock);
        call("access", value -> {
            JSONObject access = (JSONObject) value;
            accessState = accessState(access);
            scheduleAccessCheck();
            if (paymentReturnPending) {
                paymentReturnPending = false;
                paymentConfirmationPending = !access.optBoolean("active");
                paymentCheckCount = 0;
            }
            if (access.optBoolean("active") && paymentConfirmationPending) {
                paymentConfirmationPending = false;
                timer.removeCallbacks(paymentConfirmationPoll);
                Toast.makeText(this, "Payment confirmed · subscription active", Toast.LENGTH_LONG).show();
            }
            if (!access.optBoolean("enabled", true)) {
                clearAttachments();
                page("Account deactivated");
                String email = session.optJSONObject("user").optString("email");
                if (!email.isEmpty()) label("Signed in as " + email);
                label("Contact the private chate admin to restore access.");
                button("Refresh access", this::home);
                button("Lock", this::lock);
                button("Sign out", this::logout);
                return;
            }
            boolean admin = access.optBoolean("admin");
            boolean adminApp = isAdminApp();
            if (adminApp != admin) {
                clearAttachments();
                page(adminApp ? "Admin sign in required" : "User sign in required");
                label(adminApp
                        ? "Sign in with an Admin account to use the Admin dashboard."
                        : "This account is an Admin account. Open the Privacy Chat Admin app instead.");
                button("Sign out", this::logout);
                return;
            }
            if (!access.getBoolean("active")) {
                // Server decides eligibility and atomically prevents duplicate claims.
                if (!admin && access.isNull("start") && !trialAttempted && online()) {
                    trialAttempted = true;
                    task(() -> {
                        try { return claimTrial(); }
                        catch (Exception ignored) { return false; }
                    }, result -> {
                        if (Boolean.TRUE.equals(result)) home();
                        else subscription(access);
                    });
                } else subscription(access);
                return;
            }

            if (!admin && showDeferredAttachment()) return;
            if (admin) {
                adminDashboard();
                return;
            }
            String endDate=displayValue(access,"end");
            TextView accessBadge = label("●  " + ("—".equals(endDate) ? "Account active" : "Active until " + endDate));
            accessBadge.setTextColor(0xffff91c7);
            accessBadge.setTextSize(13);
            if (!online()) label("Offline mode · saved conversations and photos are available. New messages will sync when connected.");
            LinearLayout privacyCard = new LinearLayout(this);
            privacyCard.setGravity(Gravity.CENTER_VERTICAL);
            privacyCard.setPadding(dp(14), dp(11), dp(14), dp(11));
            privacyCard.setBackground(panel(0xff1b101d, 0xff58304e, 16));
            LinearLayout.LayoutParams privacyLayout = new LinearLayout.LayoutParams(-1, -2);
            privacyLayout.setMargins(0, dp(4), 0, dp(8));
            root.addView(privacyCard, privacyLayout);
            TextView lockMark = new TextView(this);
            lockMark.setText("🔒");
            lockMark.setTextSize(21);
            lockMark.setPadding(0, 0, dp(12), 0);
            privacyCard.addView(lockMark);
            TextView privacyText = new TextView(this);
            privacyText.setText("Private conversations\nMessages and photos stay until you choose to delete them.");
            privacyText.setTextColor(0xfff1d9e8);
            privacyText.setTextSize(12);
            privacyCard.addView(privacyText, new LinearLayout.LayoutParams(0, -2, 1));
            dashboardSection("Conversations");
            LinearLayout chatActions = dashboardRow();
            dashboardButton(chatActions, "New chat", true, () -> entry(false));
            dashboardButton(chatActions, "Create group", false, () -> entry(true));
            call("rooms", result -> {
                JSONArray rooms = (JSONArray) result;
                JSONArray conversations = new JSONArray();
                JSONArray invitations = new JSONArray();
                for (int i = 0; i < rooms.length(); i++) {
                    JSONObject room = rooms.getJSONObject(i);
                    if (room.getBoolean("accepted")) {
                        conversations.put(room);
                    } else {
                        invitations.put(room);
                    }
                }
                showConversationSearch(conversations);
                if (invitations.length() > 0) {
                    dashboardSection("Invitations");
                    for (int i = 0; i < invitations.length(); i++) {
                        JSONObject room = invitations.getJSONObject(i);
                        String id = room.getString("room");
                        label("Invitation · " + room.getString("title") + "\nNot available · accept to open chat");
                        LinearLayout actions = dashboardRow();
                        dashboardButton(actions, "Accept", true, () -> call("accept", ignored -> home(), "room", id));
                        dashboardButton(actions, "Decline", false, () -> call("decline", ignored -> home(), "room", id));
                    }
                }
                dashboardButton(root, "Backup chats & photos", false, this::confirmBackup);
                if (isPlayUserBuild()) return;
                dashboardSection("Subscription");
                dashboardButton(root, "Subscription / payment request", false, () -> subscription(access));
                task(this::paymentRequests, response -> {
                    JSONArray requests = (JSONArray) response;
                    for (int i = 0; i < requests.length(); i++) {
                        JSONObject request = requests.getJSONObject(i);
                        String state = request.optString("status");
                        if ("requested".equalsIgnoreCase(state) || "rejected".equalsIgnoreCase(state)) {
                            label("Payment request · " + price(request.optLong("amount_paise", CloudConfig.MONTHLY_PRICE_PAISE)) + " · " + request.optString("reason"));
                            if ("rejected".equalsIgnoreCase(state)) {
                                label("Review note: " + request.optString("admin_note", "Please resubmit proof."));
                            }
                            dashboardButton(root, "Submit payment proof", true, () -> subscription(access));
                        } else if ("pending".equalsIgnoreCase(state)) {
                            label("Payment proof submitted · waiting for Admin approval.");
                        }
                    }
                });
            });
        });
    }
    private void adminDashboard() {
        page("Privacy Chat Admin");
        label("Subscription and payment overview");
        dashboardSection("Overview");
        LinearLayout firstRow = dashboardRow();
        adminRegisteredValue = adminMetric(firstRow, "Registered users");
        adminActiveValue = adminMetric(firstRow, "Active users");
        LinearLayout secondRow = dashboardRow();
        adminExpiredValue = adminMetric(secondRow, "Expired users");
        adminCollectionValue = adminMetric(secondRow, "Collected");
        dashboardSection("Payments");
        adminPaymentStatus = label("Checking pending UPI payments…");
        button("Review pending payments", this::reviews);
        LinearLayout reportLinks = dashboardRow();
        dashboardButton(reportLinks, "Payment history", false, this::adminPaymentHistory);
        dashboardButton(reportLinks, "Monthly collection", false, this::adminMonthlyCollection);
        dashboardSection("Users");
        button("Users & access", this::adminUsers);
        dashboardSection("Subscription");
        button("Subscription price & offers", this::adminPricing);
        dashboardSection("Account");
        LinearLayout accountActions = dashboardRow();
        dashboardButton(accountActions, "Refresh", false, this::home);
        dashboardButton(accountActions, "Lock", false, this::lock);
        task(() -> CloudPurchase.adminReport(token()), value -> renderAdminOverview((JSONObject) value));
        scheduleAdminPaymentPoll(0);
    }
    private TextView adminMetric(LinearLayout row, String title) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(13), dp(12), dp(8), dp(12));
        card.setBackground(panel(0xff321526, 0xff72405a, 16));
        LinearLayout.LayoutParams cardLayout = new LinearLayout.LayoutParams(0, dp(76), 1f);
        cardLayout.setMargins(0, 0, dp(9), dp(9));
        row.addView(card, cardLayout);
        TextView value = new TextView(this);
        value.setText("—");
        value.setTextColor(0xffffc3dc);
        value.setTextSize(21);
        value.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(value);
        TextView caption = new TextView(this);
        caption.setText(title);
        caption.setTextColor(0xfff2d4e2);
        caption.setTextSize(12);
        card.addView(caption);
        return value;
    }
    private void renderAdminOverview(JSONObject report) throws Exception {
        JSONObject summary = report.optJSONObject("summary");
        if (summary == null) throw new Exception("Admin summary is unavailable. Refresh and try again.");
        if (adminRegisteredValue != null) adminRegisteredValue.setText(String.valueOf(summary.optInt("registered")));
        if (adminActiveValue != null) adminActiveValue.setText(String.valueOf(summary.optInt("active")));
        if (adminExpiredValue != null) adminExpiredValue.setText(String.valueOf(summary.optInt("expired")));
        if (adminCollectionValue != null) adminCollectionValue.setText(price(summary.optLong("total_collection_paise")));
    }
    private JSONObject fetchAdminReport() throws Exception {
        return CloudPurchase.adminReport(token());
    }
    private void adminUsers() {
        page("Users & access");
        button("Admin dashboard", this::home);
        label("Manage customer access. Admin accounts are protected.");
        task(this::fetchAdminReport, value -> {
            JSONArray users = ((JSONObject) value).optJSONArray("users");
            if (users == null || users.length() == 0) { label("No registered users."); return; }
            for (int i = 0; i < users.length(); i++) {
                JSONObject user = users.getJSONObject(i);
                String userId = user.optString("id");
                String email = user.optString("email", "Unknown user");
                boolean protectedAdmin = user.optBoolean("is_admin");
                boolean enabled = user.optBoolean("enabled", true);
                boolean free = user.optBoolean("free_testing");
                label(email + " · " + user.optString("status", "Inactive"));
                label("Subscription: " + user.optString("start", "—") + " → " + user.optString("end", "—"));
                if (protectedAdmin) {
                    label("Protected Admin account");
                    continue;
                }
                LinearLayout actions = dashboardRow();
                dashboardButton(actions, enabled ? "Deactivate" : "Restore access", false, () ->
                        new AlertDialog.Builder(this).setTitle(enabled ? "Deactivate user?" : "Restore user access?")
                                .setMessage(email).setNegativeButton("Cancel", null)
                                .setPositiveButton("Confirm", (dialog, which) ->
                                        call("set_user_enabled", ignored -> adminUsers(),
                                                "user_id", userId, "value", !enabled)).show());
                dashboardButton(actions, free ? "Remove free access" : "Grant free access", false, () ->
                        new AlertDialog.Builder(this).setTitle(free ? "Remove free access?" : "Grant free access?")
                                .setMessage(email).setNegativeButton("Cancel", null)
                                .setPositiveButton("Confirm", (dialog, which) ->
                                        call("set_free_testing", ignored -> adminUsers(),
                                                "user_id", userId, "value", !free)).show());
            }
        });
    }
    private void adminPaymentHistory() {
        page("Payment history");
        button("Admin dashboard", this::home);
        task(this::fetchAdminReport, value -> {
            JSONArray payments = ((JSONObject) value).optJSONArray("payments");
            if (payments == null || payments.length() == 0) { label("No payment records."); return; }
            for (int i = 0; i < Math.min(payments.length(), 50); i++) {
                JSONObject payment = payments.getJSONObject(i);
                label(payment.optString("email", "User") + " · " + price(payment.optLong("amount"))
                        + " · " + payment.optString("status", "unknown"));
                label("UPI reference: " + payment.optString("reference", "—")
                        + " · " + payment.optString("date", "—"));
            }
        });
    }
    private void adminMonthlyCollection() {
        page("Monthly collection");
        button("Admin dashboard", this::home);
        task(this::fetchAdminReport, value -> {
            JSONArray months = ((JSONObject) value).optJSONArray("monthly");
            if (months == null || months.length() == 0) { label("No approved payments yet."); return; }
            for (int i = 0; i < months.length(); i++) {
                JSONObject month = months.getJSONObject(i);
                label(month.optString("month", "—") + " · " + month.optInt("count") + " approvals"
                        + " · " + price(month.optLong("amount_paise")));
            }
        });
    }
    private void scheduleAdminPaymentPoll(long delayMs) {
        timer.removeCallbacks(adminPaymentPoll);
        if (isAdminApp() && owner && foreground) {
            timer.postDelayed(adminPaymentPoll, delayMs);
        }
    }
    private void pollAdminPayments() {
        if (!isAdminApp() || !owner || !foreground || isDestroyed()) return;
        if (adminPaymentCheckRunning) {
            scheduleAdminPaymentPoll(5000);
            return;
        }
        if (!online()) {
            if (adminPaymentStatus != null) adminPaymentStatus.setText("Offline · payment alerts will resume when connected.");
            scheduleAdminPaymentPoll(15000);
            return;
        }
        adminPaymentCheckRunning = true;
        executeBackground(() -> {
            try {
                JSONArray payments = (JSONArray) rpc("payments", new JSONObject());
                java.util.Set<String> current = new java.util.HashSet<>();
                for (int i = 0; i < payments.length(); i++) current.add(payments.getJSONObject(i).optString("id"));
                runOnUiThread(() -> {
                    adminPaymentCheckRunning = false;
                    if (isDestroyed() || !owner) return;
                    boolean arrived = false;
                    if (adminPaymentBaselineReady) {
                        for (String id : current) if (!id.isEmpty() && !knownAdminPendingIds.contains(id)) arrived = true;
                    }
                    knownAdminPendingIds.clear();
                    knownAdminPendingIds.addAll(current);
                    adminPaymentBaselineReady = true;
                    if (adminPaymentStatus != null) {
                        adminPaymentStatus.setText(current.size() == 0 ? "No pending payments" : current.size() + " payment(s) waiting for approval");
                    }
                    if (arrived) alertAdminPayment();
                    scheduleAdminPaymentPoll(10000);
                });
            } catch (Exception failure) {
                runOnUiThread(() -> {
                    adminPaymentCheckRunning = false;
                    if (adminPaymentStatus != null && !isDestroyed()) adminPaymentStatus.setText("Could not refresh payment alerts. Tap Refresh dashboard.");
                    scheduleAdminPaymentPoll(20000);
                });
            }
        });
    }
    private void alertAdminPayment() {
        try {
            ToneGenerator tone = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 100);
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 350);
            timer.postDelayed(() -> {
                tone.startTone(ToneGenerator.TONE_PROP_BEEP, 350);
                timer.postDelayed(tone::release, 500);
            }, 450);
        } catch (Exception ignored) { }
        Toast.makeText(this, "New UPI payment is waiting for Admin approval.", Toast.LENGTH_LONG).show();
    }
    private void confirmBackup() {
        new AlertDialog.Builder(this)
                .setTitle("Back up private chats")
                .setMessage("This ZIP contains your accessible chats and shared photos. It is not password-protected. Save it somewhere private; it stays on your device until you delete it.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Choose location", (dialog, which) -> {
                    String stamp = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
                    Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("application/zip")
                            .putExtra(Intent.EXTRA_TITLE, "PrivacyChat_Backup_" + stamp + ".zip");
                    try { startActivityForResult(intent, 19); }
                    catch (Exception e) { status.setText("Could not open the file picker."); }
                })
                .show();
    }

    private Object exportBackup(Uri destination) throws Exception {
        File work = new File(getCacheDir(), "privacy-chat-backup-" + System.currentTimeMillis());
        File photos = new File(work, "photos");
        if (!photos.mkdirs() && !photos.isDirectory()) throw new Exception("Could not prepare backup storage.");
        File messagesFile = new File(work, "messages.jsonl");
        File roomsFile = new File(work, "conversations.json");
        JSONArray rooms = (JSONArray) rpc("rooms", new JSONObject());
        JSONArray exportedRooms = new JSONArray();
        int messageCount = 0;
        int photoCount = 0;
        try {
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(messagesFile), StandardCharsets.UTF_8)) {
                for (int roomIndex = 0; roomIndex < rooms.length(); roomIndex++) {
                    JSONObject room = rooms.getJSONObject(roomIndex);
                    if (!room.optBoolean("accepted")) continue;
                    String roomId = room.optString("room");
                    JSONObject roomInfo = new JSONObject();
                    roomInfo.put("room_id", roomId);
                    roomInfo.put("title", room.optString("title", "Chat"));
                    roomInfo.put("kind", room.optString("kind", "personal"));
                    exportedRooms.put(roomInfo);

                    Long before = null;
                    while (true) {
                        JSONObject request = args("room", roomId);
                        if (before != null) request.put("before", before);
                        JSONArray page = (JSONArray) rpc("messages", request);
                        if (page.length() == 0) break;
                        for (int i = 0; i < page.length(); i++) {
                            JSONObject message = page.getJSONObject(i);
                            JSONObject record = new JSONObject();
                            record.put("room_id", roomId);
                            record.put("conversation", room.optString("title", "Chat"));
                            record.put("message_id", message.optLong("id"));
                            record.put("sender", message.optString("email", "Member"));
                            record.put("body", message.optString("body", ""));
                            record.put("sent_at", message.optString("sent_at", ""));
                            if (message.optBoolean("photo")) {
                                long messageId = message.optLong("id");
                                Object photoResult = rpc("photo", args("room", roomId, "id", messageId));
                                if (!(photoResult instanceof String)) throw new Exception("A shared photo could not be read; backup was stopped.");
                                byte[] bytes = Base64.decode((String) photoResult, Base64.DEFAULT);
                                String photoName = "photos/" + roomId + "_" + messageId + ".jpg";
                                File photoFile = new File(photos, roomId + "_" + messageId + ".jpg");
                                try (OutputStream out = new FileOutputStream(photoFile)) { out.write(bytes); }
                                record.put("photo_file", photoName);
                                photoCount++;
                            } else {
                                record.put("photo_file", JSONObject.NULL);
                            }
                            writer.write(record.toString());
                            writer.write("\n");
                            messageCount++;
                        }
                        if (page.length() < 40) break;
                        before = page.getJSONObject(0).optLong("id");
                    }
                }
            }
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(roomsFile), StandardCharsets.UTF_8)) {
                writer.write(exportedRooms.toString(2));
            }
            try (OutputStream raw = getContentResolver().openOutputStream(destination);
                 ZipOutputStream zip = new ZipOutputStream(raw, StandardCharsets.UTF_8)) {
                if (raw == null) throw new Exception("Could not write the selected backup file.");
                putZipFile(zip, messagesFile, "messages.jsonl");
                putZipFile(zip, roomsFile, "conversations.json");
                File[] photoFiles = photos.listFiles();
                if (photoFiles != null) for (File photoFile : photoFiles) {
                    putZipFile(zip, photoFile, "photos/" + photoFile.getName());
                }
                zip.putNextEntry(new ZipEntry("README.txt"));
                zip.write(("Privacy Chat backup\nContains accessible conversations and shared JPG photos.\n"
                        + "Messages are in UTF-8 JSON Lines format; conversations.json lists the chats.\n"
                        + "This archive is not password-protected. Keep it in a private location.\n")
                        .getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            return new JSONObject().put("messages", messageCount).put("photos", photoCount);
        } finally {
            deleteBackupTree(work);
        }
    }

    private static void putZipFile(ZipOutputStream zip, File file, String entryName) throws Exception {
        zip.putNextEntry(new ZipEntry(entryName));
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) zip.write(buffer, 0, count);
        }
        zip.closeEntry();
    }

    private static void deleteBackupTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteBackupTree(child);
        file.delete();
    }

    private void entry(boolean group){
        page(group?"New group":"Personal chat");EditText e=field(group?"Group name":"Registered contact email",group?1:33);
        button(group?"Create":"Invite",()->call(group?"group":"personal",v->home(),group?"title":"email",e.getText().toString()));button("Dashboard",this::home);
    }
    private void conversationPage(String title) {
        currentPageTitle = title;
        timer.removeCallbacks(messagePoll);
        timer.removeCallbacks(presencePoll);
        pinkUserDashboard = false;
        activeRoom = null;
        messageList = null;
        screen++;
        busy = false;
        settingSecrets = false;

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(10));
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xff360f2b, 0xff180915, 0xff180915}));
        setContentView(root);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(dp(16) + insets.getSystemWindowInsetLeft(),
                    dp(12) + insets.getSystemWindowInsetTop(),
                    dp(16) + insets.getSystemWindowInsetRight(),
                    dp(10) + insets.getSystemWindowInsetBottom());
            return insets;
        });
        root.requestApplyInsets();

        TextView heading = label(title);
        heading.setTextSize(27);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setTextColor(0xffffedf7);
        status = label("");
        status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);

    }

    private void conversationMessagesViewport() {
        pageScroll = new ScrollView(this);
        pageScroll.setFillViewport(true);
        messageList = new LinearLayout(this);
        messageList.setOrientation(LinearLayout.VERTICAL);
        messageList.setPadding(dp(10), dp(12), dp(10), dp(12));
        messageList.setBackground(panel(0xff210c1a, 0xff51233d, 20));
        pageScroll.addView(messageList, new ScrollView.LayoutParams(-1, -2));
        LinearLayout.LayoutParams viewportLayout = new LinearLayout.LayoutParams(-1, 0, 1f);
        viewportLayout.bottomMargin = dp(8);
        root.addView(pageScroll, viewportLayout);
    }

    private void thread(JSONObject room,Long before){
        thread(room,before,"");
    }
    private void thread(JSONObject room,Long before,String initialDraft){
        if (!owner) return;
        String id=room.optString("room");
        String title=room.optString("title","Chat");
        conversationPage("Conversation");

        LinearLayout identity=dashboardRow();
        identity.setGravity(Gravity.CENTER_VERTICAL);
        identity.setBackground(panel(0xff3c1632,0xff8b3c63,20));
        identity.setPadding(dp(12),dp(12),dp(12),dp(12));
        LinearLayout.LayoutParams identityLayout=(LinearLayout.LayoutParams)identity.getLayoutParams();
        identityLayout.bottomMargin=dp(10);

        TextView avatar=new TextView(this);
        String first=title.trim();
        avatar.setText(first.isEmpty()?"C":first.substring(0,1).toUpperCase(java.util.Locale.ROOT));
        avatar.setTextColor(0xffffedf7);
        avatar.setTextSize(20);
        avatar.setTypeface(Typeface.DEFAULT_BOLD);
        avatar.setGravity(Gravity.CENTER);
        avatar.setBackground(panel(0xffa42062,0xffe65a9f,50));
        identity.addView(avatar,new LinearLayout.LayoutParams(dp(48),dp(48)));

        LinearLayout identityText=new LinearLayout(this);
        identityText.setOrientation(LinearLayout.VERTICAL);
        identityText.setPadding(dp(12),0,0,0);
        identity.addView(identityText,new LinearLayout.LayoutParams(0,-2,1f));
        TextView roomName=new TextView(this);
        roomName.setText(title);
        roomName.setTextColor(0xffffedf7);
        roomName.setTextSize(18);
        roomName.setTypeface(Typeface.DEFAULT_BOLD);
        identityText.addView(roomName);
        TextView roomHint=new TextView(this);
        roomHint.setText("Private conversation");
        roomHint.setTextColor(0xffff9bc9);
        roomHint.setTextSize(12);
        identityText.addView(roomHint);
        roomPresence=new TextView(this);
        roomPresence.setText("Checking status…");
        roomPresence.setTextColor(0xffd7a6c1);
        roomPresence.setTextSize(12);
        identityText.addView(roomPresence);

        LinearLayout navigation=dashboardRow();
        dashboardButton(navigation,"Members",false,()->members(room));
        dashboardButton(navigation,"Refresh",false,()->thread(room,null));
        dashboardButton(navigation,"Search",false,()->searchMessages(room));
        conversationMessagesViewport();

        EditText body=field("Write a message…",android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        body.setMaxLines(3);
        body.setText(initialDraft);
        body.setSelection(body.length());
        body.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4000)});
        LinearLayout composer=dashboardRow();
        dashboardButton(composer,"Chats",false,this::home);
        dashboardButton(composer,"Photo",false,()->{
            photoRoom=room;
            Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
            try { startActivityForResult(intent, 17); }
            catch (Exception ex) { photoRoom = null; error(ex); }
        });
        dashboardButton(composer, "Send", true, () -> {
            String draft = body.getText().toString();
            if (draft.trim().isEmpty()) { status.setText("Enter a message."); return; }
            call("send", result -> {
                if (draft.contentEquals(body.getText())) body.setText("");
                boolean queued = result instanceof JSONObject && ((JSONObject) result).optBoolean("queued");
                if (queued || before != null) {
                    thread(room, null);
                    if (queued) status.setText("Saved securely on this device · will send automatically when internet returns.");
                } else {
                    scheduleMessagePoll(0);
                }
            }, "room", id, "body", draft, "client_id", java.util.UUID.randomUUID().toString());
        });

        newestMessage=0;
        renderedMessageIds.clear();
        activeRoom=room;
        if("group".equals(room.optString("kind"))) roomPresence.setText("Group conversation");
        call("messages",v->{
            JSONArray messages=(JSONArray)v;
            if(messages.length()==40)button("Earlier messages",()->thread(room,messages.optJSONObject(0).optLong("id")));
            appendMessages(room,messages,false);
            if (activeRoom == room) scheduleMessagePoll(5000);
        },"room",id,"before",before);
        if(!"group".equals(room.optString("kind"))){
            timer.removeCallbacks(presencePoll);
            pollPresence();
        }
    }
    private void pollPresence(){
        if(!owner||!foreground||activeRoom==null||roomPresence==null||"group".equals(activeRoom.optString("kind")))return;
        final JSONObject room=activeRoom;
        final TextView label=roomPresence;
        final int version=screen;
        final String id=room.optString("room");
        executeBackground(()->{
            try{
                String response=CloudPurchase.request("/rest/v1/rpc/privacy_chat_presence",token(),args("p_room_id",id));
                String state=new JSONObject(response).optString("state","");
                final String text;
                final int color;
                if("online".equals(state)){text="Online";color=0xff70d6a5;}
                else if("offline".equals(state)){text="Offline";color=0xffff8c9c;}
                else if("pending".equals(state)){text="Invitation pending";color=0xffffd27a;}
                else{text="Status unavailable";color=0xffd7a6c1;}
                runOnUiThread(()->{
                    if(version!=screen||activeRoom!=room||roomPresence!=label||!owner||!foreground||isDestroyed())return;
                    label.setText(text);label.setTextColor(color);
                    timer.postDelayed(presencePoll,15000);
                });
            }catch(Exception ignored){
                // A failed presence check is local to the status label; it must not surface
                // as a chat error or prevent sending a message while the peer is offline.
                runOnUiThread(()->{
                    if(version!=screen||activeRoom!=room||roomPresence!=label||!owner||!foreground||isDestroyed())return;
                    label.setText("Status unavailable");label.setTextColor(0xffd7a6c1);
                    timer.postDelayed(presencePoll,15000);
                });
            }
        });
    }
    private void appendMessages(JSONObject room,JSONArray messages,boolean onlyNew)throws Exception{
        if(messageList==null)return;
        int previousCount = messageList.getChildCount();
        String myEmail=session==null?"":session.optJSONObject("user").optString("email","");
        for(int i=0;i<messages.length();i++){
            JSONObject m=messages.getJSONObject(i);
            long messageId=m.optLong("id");
            if(onlyNew&&messageId<=newestMessage)continue;

            String sender=m.optString("email","Member");
            boolean mine=sender.equalsIgnoreCase(myEmail);
            LinearLayout line=new LinearLayout(this);
            line.setGravity(mine?Gravity.END:Gravity.START);
            LinearLayout.LayoutParams lineLayout=new LinearLayout.LayoutParams(-1,-2);
            lineLayout.bottomMargin=dp(9);

            LinearLayout bubble=new LinearLayout(this);
            bubble.setOrientation(LinearLayout.VERTICAL);
            bubble.setPadding(dp(12),dp(9),dp(12),dp(8));
            bubble.setBackground(panel(mine?0xff8f1b58:0xff35162c,mine?0xffdc5799:0xff75405b,18));
            TextView who=new TextView(this);
            String senderName=sender;
            int at=senderName.indexOf('@');
            if(at>0)senderName=senderName.substring(0,at);
            who.setText(mine?"You":senderName);
            who.setTextColor(mine?0xffffd2e6:0xffff8fc1);
            who.setTextSize(12);
            who.setTypeface(Typeface.DEFAULT_BOLD);
            bubble.addView(who);

            TextView body=new TextView(this);
            body.setText(m.optString("body"));
            body.setTextColor(0xffffedf7);
            body.setTextSize(16);
            body.setMaxWidth(getResources().getDisplayMetrics().widthPixels-dp(92));
            body.setTextIsSelectable(true);
            body.setPadding(0,dp(3),0,dp(4));
            body.setOnLongClickListener(v -> { showMessageActions(room, m, mine); return true; });
            bubble.addView(body);

            if(m.optBoolean("photo")){
                Button viewPhoto=new Button(this);
                viewPhoto.setText("View shared photo");
                viewPhoto.setAllCaps(false);
                viewPhoto.setTextColor(0xffffedf7);
                viewPhoto.setOnLongClickListener(v -> { showMessageActions(room, m, mine); return true; });
                bubble.addView(viewPhoto);
                viewPhoto.setOnClickListener(v -> task(() -> {
                    String data = (String) rpc("photo", args("id", messageId, "room", room.optString("room")));
                    byte[] bytes = Base64.decode(data, Base64.DEFAULT);
                    Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    if (bitmap == null) throw new java.io.IOException("Could not open the shared photo.");
                    return bitmap;
                }, decoded -> {
                    ImageView image = new ImageView(this);
                    image.setAdjustViewBounds(true);
                    image.setMaxHeight(dp(260));
                    image.setImageBitmap((Bitmap) decoded);
                    image.setOnLongClickListener(imageView -> { showMessageActions(room, m, mine); return true; });
                    bubble.addView(image);
                    bubble.removeView(viewPhoto);
                }));
            }

            String sent=m.optString("sent_at","");
            String time=sent.length()>=16?sent.substring(11,16):sent;
            TextView stamp=new TextView(this);
            stamp.setText(time);
            stamp.setTextColor(0xffffb3d2);
            stamp.setTextSize(11);
            stamp.setGravity(Gravity.END);
            bubble.addView(stamp);
            bubble.setOnLongClickListener(v -> { showMessageActions(room, m, mine); return true; });
            line.addView(bubble,new LinearLayout.LayoutParams(-2,-2));
            messageList.addView(line,lineLayout);
            if(messageId>0)renderedMessageIds.add(messageId);
            if(messageId>newestMessage)newestMessage=messageId;
        }
        ScrollView viewport = pageScroll;
        if (viewport != null && messageList.getChildCount() > previousCount) {
            viewport.post(() -> viewport.fullScroll(View.FOCUS_DOWN));
        }
    }
    private void scheduleMessagePoll(long delay) {
        timer.removeCallbacks(messagePoll);
        if (owner && foreground && activeRoom != null) timer.postDelayed(messagePoll, delay);
    }

    private void showMessageActions(JSONObject room, JSONObject message, boolean mine) {
        if (!owner || activeRoom != room) return;
        String original = message.optString("body", "");
        page("Message actions");
        label(original.isEmpty() ? "Shared photo" : original);
        button("Reply", () -> thread(room, null, ChatTextTools.reply(original)));
        if (!original.trim().isEmpty() && !message.optBoolean("photo")) {
            button("Forward text", () -> forwardMessage(room, original));
        }
        button("Delete for me", () -> confirmMessageDelete(room, message, false));
        if (mine) button("Delete for everyone", () -> confirmMessageDelete(room, message, true));
        button("Cancel", () -> thread(room, null));
    }

    private void confirmMessageDelete(JSONObject room, JSONObject message, boolean everyone) {
        if (!owner) return;
        page("Confirm deletion");
        label(everyone ? "Remove this message and its photo for everyone?" : "Hide this message for your account?");
        button("Delete", () -> call(everyone ? "delete_for_everyone" : "delete_for_me",
                result -> thread(room, null), "room", room.optString("room"), "id", message.optLong("id")));
        button("Cancel", () -> thread(room, null));
    }

    private void forwardMessage(JSONObject source, String original) {
        if (!owner) return;
        page("Forward text");
        label("Choose a conversation. Only accepted conversations are listed.");
        button("Cancel", () -> thread(source, null));
        call("rooms", value -> {
            JSONArray rooms = (JSONArray)value;
            for (int i=0;i<rooms.length();i++) {
                JSONObject target=rooms.getJSONObject(i);
                if (!target.optBoolean("accepted")) continue;
                button("Forward to " + target.optString("title","Chat"), () -> {
                    if (!owner) return;
                    page("Confirm forward");
                    label("Send to " + target.optString("title","Chat") + "?");
                    label(original);
                    button("Send forwarded text", () -> call("send", result -> thread(target,null),
                            "room",target.optString("room"),"body",original,
                            "client_id",java.util.UUID.randomUUID().toString()));
                    button("Cancel", () -> forwardMessage(source,original));
                });
            }
        });
    }

    private void searchMessages(JSONObject room) {
        if (!owner) return;
        page("Search messages");
        label("Search up to 200 recent messages in this conversation.");
        EditText query=field("Search text",android.text.InputType.TYPE_CLASS_TEXT);
        LinearLayout results=new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        button("Find", () -> {
            String needle=query.getText().toString().trim();
            if (needle.isEmpty()) { status.setText("Enter search text."); return; }
            results.removeAllViews();
            task(() -> {
                JSONArray matches=new JSONArray();
                Long before=null;
                for(int page=0;page<5;page++){
                    JSONArray rows=(JSONArray)rpc("messages",args("room",room.optString("room"),"before",before));
                    long oldest=Long.MAX_VALUE;
                    for(int i=rows.length()-1;i>=0;i--){
                        JSONObject row=rows.getJSONObject(i);
                        long id=row.optLong("id");
                        if(id>0)oldest=Math.min(oldest,id);
                        if(ChatTextTools.matches(row.optString("body"),needle))matches.put(row);
                    }
                    if(rows.length()<40||oldest==Long.MAX_VALUE||(before!=null&&oldest>=before))break;
                    before=oldest;
                }
                return matches;
            }, value -> {
                JSONArray matches=(JSONArray)value;
                if(matches.length()==0) { status.setText("No matching text in the searched messages."); return; }
                status.setText(matches.length()+" matching messages");
                for(int i=0;i<matches.length();i++){
                    JSONObject row=matches.getJSONObject(i);
                    TextView item=new TextView(this);
                    item.setText(row.optString("sent_at")+" · "+row.optString("body"));
                    item.setTextColor(0xffffedf7);
                    item.setPadding(dp(8),dp(8),dp(8),dp(8));
                    results.addView(item);
                }
            });
        });
        button("Back to chat", () -> thread(room,null));
        root.addView(results,new LinearLayout.LayoutParams(-1,-2));
    }

    private void pollMessages(){
        if(!owner||!foreground||activeRoom==null||messageList==null)return;
        if (busy || !online()) {
            scheduleMessagePoll(5000);
            return;
        }
        final JSONObject room=activeRoom;final int version=screen;final String id=room.optString("room");
        executeBackground(()->{
            try{
                JSONArray messages=(JSONArray)rpc("messages",args("room",id));
                runOnUiThread(()->{
                    if(version!=screen||activeRoom!=room||!owner||!foreground||isDestroyed())return;
                    try {
                        boolean removed = false;
                        java.util.Set<Long> remoteIds = new java.util.HashSet<>();
                        long oldest = Long.MAX_VALUE;
                        for (int i = 0; i < messages.length(); i++) {
                            long messageRowId = messages.getJSONObject(i).optLong("id");
                            remoteIds.add(messageRowId);
                            if (messageRowId > 0 && messageRowId < oldest) oldest = messageRowId;
                        }
                        for (Long renderedId : new java.util.HashSet<>(renderedMessageIds)) {
                            if (!remoteIds.contains(renderedId) && (messages.length() < 40 || renderedId >= oldest)) {
                                removed = true;
                                break;
                            }
                        }
                        if (removed) {
                            int scrollY = pageScroll == null ? 0 : pageScroll.getScrollY();
                            messageList.removeAllViews();
                            renderedMessageIds.clear();
                            newestMessage = 0;
                            appendMessages(room, messages, false);
                            if (pageScroll != null) pageScroll.post(() -> pageScroll.scrollTo(0, Math.min(scrollY, pageScroll.getChildAt(0).getHeight())));
                        } else appendMessages(room,messages,true);
                    } catch(Exception e){error(e);}
                    scheduleMessagePoll(5000);
                });
            }catch(Exception e){
                runOnUiThread(()->{if(version==screen&&activeRoom==room&&owner&&foreground&&!isDestroyed())scheduleMessagePoll(5000);});
            }
        });
    }
    private void members(JSONObject room){
        String id=room.optString("room");page("Members");button("Conversation",()->thread(room,null));
        if(room.optBoolean("owner")&&"group".equals(room.optString("kind"))){EditText e=field("Registered member email",33);button("Invite member",()->call("invite",v->members(room),"room",id,"email",e.getText().toString()));}
        call("members",v->{JSONArray list=(JSONArray)v;for(int i=0;i<list.length();i++){JSONObject m=list.getJSONObject(i);label(m.optString("email")+(m.optBoolean("accepted")?"":" · Invited"));if(m.optBoolean("removable"))button("Remove "+m.optString("email"),()->call("remove",z->members(room),"room",id,"person",m.optString("person")));}},"room",id);
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if (req == 17) {
            JSONObject room = photoRoom;
            photoRoom = null;
            if (room != null && session != null && result == RESULT_OK && data != null
                    && data.getData() != null) {
                deferredPhotoRoom = room;
                deferredPhoto = data.getData();
                if (owner) home();
            }
            return;
        }
        if(result!=RESULT_OK||data==null||session==null)return;
        if(req==18){pendingPaymentProof=data.getData();status.setText("Unlock and reopen the payment request to submit the attached screenshot.");}
        else if(req==19 && data.getData()!=null){
            deferredBackup=data.getData();
            if (owner) home();
        }
    }

    // File pickers background the activity. Require a new full PIN and active
    // subscription, then an explicit confirmation before sending/exporting.
    private boolean showDeferredAttachment() {
        if (!owner) return false;
        final Uri photo = deferredPhoto, backup = deferredBackup;
        final JSONObject room = deferredPhotoRoom;
        if (photo == null && backup == null) return false;
        deferredPhoto = null; deferredPhotoRoom = null; deferredBackup = null;
        if (photo != null && room != null) {
            page("Confirm photo");
            label("Send the selected photo to " + room.optString("title", "conversation") + "?");
            button("Send selected photo", () -> sendSelectedPhoto(room, photo));
        } else if (backup != null) {
            page("Confirm backup");
            label("Export your private chats to the selected file?");
            button("Export backup", () -> task(() -> exportBackup(backup), value -> {
                JSONObject summary=(JSONObject)value;
                Toast.makeText(this,"Backup saved · "+summary.optInt("messages")+" messages",Toast.LENGTH_LONG).show();
                home();
            }));
        } else return false;
        button("Cancel", this::home);
        return true;
    }
    private String photo(Uri uri)throws Exception{
        BitmapFactory.Options opt=new BitmapFactory.Options();opt.inJustDecodeBounds=true;
        try(InputStream in=getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(in,null,opt);}
        opt.inJustDecodeBounds=false;opt.inSampleSize=1;while(Math.max(opt.outWidth,opt.outHeight)/opt.inSampleSize>1280)opt.inSampleSize*=2;
        Bitmap bitmap;try(InputStream in=getContentResolver().openInputStream(uri)){bitmap=BitmapFactory.decodeStream(in,null,opt);}
        if(bitmap==null)throw new Exception("Unsupported picture");try(ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            for(int quality=80;quality>=20;quality-=15){bytes.reset();bitmap.compress(Bitmap.CompressFormat.JPEG,quality,bytes);if(bytes.size()<=375000)return Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP);}
            throw new Exception("Choose a smaller picture");}finally{bitmap.recycle();}
    }
    private void sendSelectedPhoto(JSONObject room, Uri uri) {
        String clientId = java.util.UUID.randomUUID().toString();
        task(() -> rpc("send", args("room", room.optString("room"), "photo", photo(uri),
                "client_id", clientId)), result -> {
            boolean queued = result instanceof JSONObject && ((JSONObject) result).optBoolean("queued");
            if (queued || activeRoom == null) {
                thread(room, null);
            } else {
                scheduleMessagePoll(0);
            }
            Toast.makeText(this, queued ? "Photo queued for sending" : "Photo sent", Toast.LENGTH_SHORT).show();
        });
    }
    private static String displayValue(JSONObject o,String key){return o.isNull(key)?"—":o.optString(key);}
    protected JSONArray paymentRequests() throws Exception {
        return CloudPurchase.paymentRequests(token());
    }

    protected JSONObject paymentPricing() throws Exception {
        return CloudPurchase.paymentPricing(token());
    }

    protected JSONObject createPaymentRequest() throws Exception {
        return CloudPurchase.requestPayment(token());
    }

    protected String paymentCheckoutUrl() throws Exception {
        return CloudPurchase.createPaymentLink(token());
    }
    private static String price(long paise){
        return "₹"+(paise%100==0?String.valueOf(paise/100):String.format(Locale.US,"%.2f",paise/100.0));
    }
    private void openPrivacyPolicy() {
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
            "https://ktechclappia-sketch.github.io/Private-chate/privacy-chat-info/#privacy")));
    }
    private void openDeletionRequest() {
        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
            "https://ktechclappia-sketch.github.io/Private-chate/privacy-chat-info/#account-deletion")));
    }
    protected boolean claimTrial() throws Exception {
        return "true".equals(CloudPurchase.request("/rest/v1/rpc/privacy_claim_trial",token(),new JSONObject()).trim());
    }
    private void showTrialOption(JSONObject access) {
        if (access.optBoolean("active") || access.optBoolean("admin")
            || !access.optBoolean("enabled",true) || !access.isNull("start")) return;
        button("Start 1-hour free trial",()->task(this::claimTrial,result->{
                if (Boolean.TRUE.equals(result)) home();
                else status.setText("A free trial is unavailable for this account.");
            }));
    }
    private void subscription(JSONObject a){
        if (isPlayUserBuild()) {
            page("Privacy Chat subscription");
            label("Start: "+displayValue(a,"start")+"   End: "+displayValue(a,"end"));
            label(a.optBoolean("active") ? "Subscription active" : "Subscription inactive");
            if (!a.optBoolean("active")) {
                label("Chat access requires an active subscription. Renewal is currently unavailable in this Play build.");
                button("Support / help", this::support);
            }
            showTrialOption(a);
            button("Refresh access",this::home);
            button("Request account deletion",this::openDeletionRequest);
            button("Sign out",this::logout);
            return;
        }
        page("Privacy Chat subscription");label("Loading current price and payment requests…");
        button("Retry", () -> subscription(a));
        task(()->{
            JSONObject data=new JSONObject();
            data.put("requests",paymentRequests());
            data.put("pricing",paymentPricing());
            return data;
        },value->renderSubscription(a,(JSONObject)value));
    }
    private void renderSubscription(JSONObject a,JSONObject data)throws Exception{
        JSONArray requests=data.optJSONArray("requests");if(requests==null)requests=new JSONArray();
        JSONObject pricing=data.optJSONObject("pricing");if(pricing==null)pricing=new JSONObject();
        long base=pricing.optLong("monthly_amount_paise",CloudConfig.MONTHLY_PRICE_PAISE);
        long discount=pricing.optLong("discount_paise",0);
        long finalPrice=pricing.optLong("final_amount_paise",Math.max(100,base-discount));
        String offer=pricing.optString("offer_title","").trim();
        page("Privacy Chat subscription");
        label("Start: "+displayValue(a,"start")+"   End: "+displayValue(a,"end"));
        label("Monthly price: "+price(base));
        if(discount>0){
            label((offer.isEmpty()?"Offer":offer)+" · Save "+price(discount));
            label("You pay: "+price(finalPrice)+" per month");
        }else label("You pay: "+price(finalPrice)+" per month");
        showTrialOption(a);
        label("UPI ID: "+CloudConfig.UPI_ID);
        if (a.optBoolean("admin")) {
            button("Manage price & offer",this::adminPricing);
        } else if(a.optBoolean("enabled",true)) {
            JSONObject open=null;
            for(int i=0;i<requests.length();i++){
                JSONObject candidate=requests.getJSONObject(i);
                String state=candidate.optString("status","");
                if("requested".equalsIgnoreCase(state)||"rejected".equalsIgnoreCase(state)||"pending".equalsIgnoreCase(state)){
                    open=candidate;break;
                }
            }
            if(open==null || !"pending".equalsIgnoreCase(open.optString("status"))){
                button("Secure checkout",()->{
                    if(!online()){status.setText("Connect to the internet to open checkout.");return;}
                    task(this::paymentCheckoutUrl,value->{
                        startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse((String)value)));
                    });
                });
            }
            if(open==null){
                String purchaseLabel = a.optBoolean("active") ? "Create UPI payment request"
                        : (a.isNull("end") ? "Add subscription" : "Renew subscription") + " · " + price(finalPrice);
                button(purchaseLabel,()->{
                    if(!online()){status.setText("Connect to the internet to request payment.");return;}
                    task(this::createPaymentRequest,v->{status.setText("Payment request created. Current offer is saved for this payment.");subscription(a);});
                });
            }else{
                String id=open.optString("id"),state=open.optString("status","requested");
                long requestAmount=open.optLong("amount_paise",finalPrice);
                long requestBase=open.optLong("base_amount_paise",requestAmount);
                long requestDiscount=open.optLong("discount_paise",0);
                String requestOffer=open.optString("offer_title","").trim();
                label("Payment request · "+state.toUpperCase(Locale.ROOT));
                if(requestDiscount>0)label((requestOffer.isEmpty()?"Offer":requestOffer)+" · "+price(requestBase)+" − "+price(requestDiscount));
                label("Amount to pay: "+price(requestAmount));
                if("pending".equalsIgnoreCase(state)){
                    label("Payment proof submitted. Admin approval is pending; do not pay again yet.");
                }else{
                    label("Pay the exact amount above to this UPI ID, then submit the UTR and screenshot.");
                    button("Open UPI app · "+price(requestAmount),()->{
                        if(!online()){status.setText("Connect to the internet before paying.");return;}
                        Uri pay=Uri.parse("upi://pay").buildUpon().appendQueryParameter("pa",CloudConfig.UPI_ID)
                                .appendQueryParameter("pn","Privacy Chat")
                                .appendQueryParameter("am",String.format(Locale.US,"%.2f",requestAmount/100.0))
                                .appendQueryParameter("cu","INR").appendQueryParameter("tn","Privacy Chat monthly subscription").build();
                        try{startActivity(new Intent(Intent.ACTION_VIEW,pay));}
                        catch(Exception ex){status.setText("No UPI app opened. Pay the exact amount to the UPI ID shown above.");}
                    });
                    button("Copy UPI ID",()->{
                        try{
                            android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Privacy Chat UPI ID",CloudConfig.UPI_ID));
                            status.setText("UPI ID copied.");
                        }catch(Exception ex){status.setText("UPI ID: "+CloudConfig.UPI_ID);}
                    });
                    EditText utr=field("UPI UTR / transaction reference",android.text.InputType.TYPE_CLASS_TEXT);
                    button(pendingPaymentProof!=null&&id.equals(paymentProofRequestId)?"Screenshot attached · choose another":"Attach payment screenshot",()->{
                        paymentProofRequestId=id;
                        Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
                        try{startActivityForResult(pick,18);}catch(Exception ex){status.setText("Could not open your photos.");}
                    });
                    if(pendingPaymentProof!=null&&id.equals(paymentProofRequestId))label("Payment screenshot is attached.");
                    button("Submit payment for Admin approval",()->{
                        String reference=utr.getText().toString().trim();Uri proof=pendingPaymentProof;
                        if(reference.length()<8||reference.length()>80){status.setText("Enter the UTR/reference number (8–80 characters).");return;}
                        if(proof==null||!id.equals(paymentProofRequestId)){status.setText("Attach the payment screenshot first.");return;}
                        if(!online()){status.setText("Connect to the internet to submit payment proof.");return;}
                        task(()->{
                            byte[] jpeg=Base64.decode(photo(proof),Base64.DEFAULT);
                            CloudPurchase.submitProof(token(),uid(),id,reference,jpeg);return null;
                        },v->{pendingPaymentProof=null;paymentProofRequestId=null;status.setText("Payment proof sent to Admin.");subscription(a);});
                    });
                }
                String reason=open.optString("reason","").trim();if(!reason.isEmpty())label("Note: "+reason);
            }
        }
        button("My account",this::account);button("Refresh access",this::home);button("Lock",this::lock);
    }
    private void account(){
        page("My account");button("Dashboard",this::home);button("Lock",this::lock);
        call("access",value->{
            JSONObject a=(JSONObject)value;
            task(()->{
                JSONObject data=new JSONObject();String bearer=token();
                try{String q="/rest/v1/privacy_payments?select=amount_paise,upi_reference,status,created_at&user_id=eq."+Uri.encode(uid())+"&order=created_at.desc&limit=20";data.put("payments",new JSONArray(CloudPurchase.request(q,bearer,null)));}
                catch(Exception e){data.put("payments_error",e.getMessage()==null?"Unavailable":e.getMessage());}
                try{data.put("pricing",CloudPurchase.paymentPricing(bearer));}catch(Exception ignored){}
                try{data.put("devices",new JSONArray(CloudPurchase.request("/rest/v1/rpc/privacy_chat_list_devices",bearer,new JSONObject())));}
                catch(Exception e){data.put("devices_error",e.getMessage()==null?"Unavailable":e.getMessage());}
                return data;
            },data->renderAccount(a,(JSONObject)data));
        });
    }
    private void renderAccount(JSONObject a,JSONObject data)throws Exception{
        page("My account");button("Dashboard",this::home);button("Lock",this::lock);
        String email=session.optJSONObject("user").optString("email","—");
        label("Verified account: "+email);
        String state=!a.optBoolean("enabled",true)?"Deactivated":a.optBoolean("active")?(a.optBoolean("admin")?"Admin access":"Active"):"Inactive / expired";
        JSONObject pricing=data.optJSONObject("pricing");
        long planAmount=pricing==null?CloudConfig.MONTHLY_PRICE_PAISE:pricing.optLong("final_amount_paise",CloudConfig.MONTHLY_PRICE_PAISE);
        label("Access: "+state);label("Current monthly payment: "+price(planAmount));
        label("Subscription start: "+displayValue(a,"start"));label("Subscription end: "+displayValue(a,"end"));
        label("Latest payment: "+displayValue(a,"payment"));
        button("Subscription / renew",()->subscription(a));button("Support / help",this::support);
        button("Request account deletion",this::openDeletionRequest);
        label("Payment history");
        JSONArray payments=data.optJSONArray("payments");
        if(payments==null)label("Payment history unavailable: "+data.optString("payments_error","Please refresh."));
        else if(payments.length()==0)label("No payments submitted.");
        else for(int i=0;i<payments.length();i++){JSONObject p=payments.getJSONObject(i);long paise=p.optLong("amount_paise",10000);label("₹"+(paise/100)+" · "+p.optString("status")+" · "+p.optString("created_at")+" · "+p.optString("upi_reference"));}
        label("My devices");
        JSONArray devices=data.optJSONArray("devices");
        if(devices==null)label("Device list unavailable: "+data.optString("devices_error","Please refresh."));
        else if(devices.length()==0)label("No registered devices.");
        else for(int i=0;i<devices.length();i++){JSONObject d=devices.getJSONObject(i);label(d.optString("device_name","Android device")+" · "+d.optString("platform","Android")+" · Last active "+d.optString("last_seen_at","—"));}
    }
    private void support(){
        page("Support / help");button("My account",this::account);button("Lock",this::lock);
        label("For sign-in, subscription, or payment approval help, contact your KTech administrator.");
        label("Never share your account password or secret chat password.");
    }
    private static int parseRupees(String text)throws Exception{
        String clean=text==null?"":text.trim();
        if(!clean.matches("[0-9]{1,6}"))throw new Exception("Enter a whole-rupee amount (1 to 100000).");
        return Math.multiplyExact(Integer.parseInt(clean),100);
    }
    private void adminPricing(){
        page("Subscription price & offer");button("Dashboard",this::home);
        label("The discount is a fixed rupee amount and applies to new payment requests until you change it.");
        task(()->CloudPurchase.paymentPricing(token()),value->renderAdminPricing((JSONObject)value));
    }
    private void renderAdminPricing(JSONObject pricing){
        page("Subscription price & offer");button("Dashboard",this::home);
        int base=pricing.optInt("monthly_amount_paise",CloudConfig.MONTHLY_PRICE_PAISE);
        int discount=pricing.optInt("discount_paise",0);
        EditText monthly=field("Monthly price in rupees",android.text.InputType.TYPE_CLASS_NUMBER);monthly.setText(String.valueOf(base/100));
        EditText offerAmount=field("Fixed discount in rupees",android.text.InputType.TYPE_CLASS_NUMBER);offerAmount.setText(String.valueOf(discount/100));
        EditText offerTitle=field("Offer name (optional)",android.text.InputType.TYPE_CLASS_TEXT);offerTitle.setText(pricing.optString("offer_title",""));
        label("Current amount user pays: "+price(pricing.optLong("final_amount_paise",base-discount)));
        button("Save price & offer",()->{
            try{
                int pricePaise=parseRupees(monthly.getText().toString());
                int discountPaise=parseRupees(offerAmount.getText().toString().isEmpty()?"0":offerAmount.getText().toString());
                if(pricePaise<100||pricePaise>10000000){status.setText("Monthly price must be between ₹1 and ₹100000.");return;}
                if(discountPaise>pricePaise-100){status.setText("Discount must leave at least ₹1 to pay.");return;}
                task(()->CloudPurchase.setPaymentPricing(token(),pricePaise,discountPaise,offerTitle.getText().toString()),v->{status.setText("Price and offer saved. New payment requests will use this amount.");adminPricing();});
            }catch(Exception ex){status.setText(ex.getMessage()==null?"Check the price and discount.":ex.getMessage());}
        });
        button("Review UPI payments",this::reviews);
    }
    private void reviews(){
        page("UPI payment review");button("Dashboard",this::home);button("Subscription price & offer",this::adminPricing);
        call("payments",v->{JSONArray list=(JSONArray)v;if(list.length()==0)label("No pending payments");for(int i=0;i<list.length();i++){JSONObject p=list.getJSONObject(i);String total=price(p.optLong("amount",p.optLong("amount_paise",CloudConfig.MONTHLY_PRICE_PAISE)));label(p.optString("email")+" · "+total+" · UTR "+p.optString("reference"));button("Confirm "+total+" received",()->call("approve",z->reviews(),"id",p.optString("id")));button("Reject",()->call("reject",z->reviews(),"id",p.optString("id")));}});
    }
}

