package net.typeblog.shelter.ui;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import net.typeblog.shelter.R;
import net.typeblog.shelter.ShelterApplication;
import net.typeblog.shelter.services.IAppInstallCallback;
import net.typeblog.shelter.services.IGetAppsCallback;
import net.typeblog.shelter.services.ILoadIconCallback;
import net.typeblog.shelter.services.IShelterService;
import net.typeblog.shelter.services.IStartActivityProxy;
import net.typeblog.shelter.services.KillerService;
import net.typeblog.shelter.util.ApplicationInfoWrapper;
import net.typeblog.shelter.util.LocalStorageManager;
import net.typeblog.shelter.util.Utility;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class MainActivity extends AppCompatActivity {
    private static final String PLAY_STORE = "com.android.vending";

    private final ActivityResultLauncher<Void> mStartSetup =
            registerForActivityResult(new SetupWizardActivity.SetupContract(), this::setupCb);
    // Logic of the following intents are quite complicated; use the generic contract for more control
    private final ActivityResultLauncher<Intent> mTryStartWorkService =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), this::tryStartWorkServiceCb);
    private final ActivityResultLauncher<Intent> mBindWorkService =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), this::bindWorkServiceCb);

    private LocalStorageManager mStorage = null;

    // Flag to avoid double-killing our services while restarting
    private boolean mRestarting = false;

    // Two services running in main / work profile
    private IShelterService mServiceMain = null;
    private IShelterService mServiceWork = null;

    private MessageView mMessage;
    private AppPickerAdapter mPicker;
    private int mPage = 0;
    // True until the first refresh() after connecting to both services
    private boolean mStarting = false;

    // Second copies, as last seen by refresh()
    private List<ApplicationInfoWrapper> mCopies = new ArrayList<>();

    // Leaves the picker and the help page; disabled on the home page
    private final OnBackPressedCallback mBackToHome = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            showPage(R.id.page_home);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        MessageView.applyInsets(this);
        mStorage = LocalStorageManager.getInstance();
        mMessage = new MessageView(this);
        getOnBackPressedDispatcher().addCallback(this, mBackToHome);
        initViews();

        if (getSystemService(DevicePolicyManager.class).isProfileOwnerApp(getPackageName())) {
            // We are now in our own profile
            // We should never start the main activity here.
            finish();
        } else {
            init();
        }
    }

    private void initViews() {
        findViewById(R.id.home_add).setOnClickListener((v) -> showPage(R.id.page_picker));
        findViewById(R.id.home_help).setOnClickListener((v) -> showPage(R.id.page_help));
        findViewById(R.id.picker_back).setOnClickListener((v) -> showPage(R.id.page_home));
        findViewById(R.id.help_back).setOnClickListener((v) -> showPage(R.id.page_home));
        findViewById(R.id.help_play).setOnClickListener((v) -> openSecondPlayStore());

        String version = "";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            // This is our own package
        }
        ((TextView) findViewById(R.id.help_about)).setText(getString(R.string.help_about, version));

        mPicker = new AppPickerAdapter(this::confirmCopy);
        RecyclerView list = findViewById(R.id.picker_list);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(mPicker);

        ((EditText) findViewById(R.id.picker_search)).addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                mPicker.filter(s.toString());
                updatePickerNothing();
            }
        });
    }

    private void showPage(int page) {
        if (mPage == R.id.page_picker && page != mPage) {
            EditText search = findViewById(R.id.picker_search);
            search.setText("");
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(search.getWindowToken(), 0);
        }
        mPage = page;
        for (int id : new int[]{R.id.page_message, R.id.page_home, R.id.page_picker, R.id.page_help}) {
            findViewById(id).setVisibility(id == page ? View.VISIBLE : View.GONE);
        }
        mBackToHome.setEnabled(page == R.id.page_picker || page == R.id.page_help);
    }

    // ==== Startup ====

    private void init() {
        mMessage.showProgress(R.string.loading, 0);
        showPage(R.id.page_message);

        if (!mStorage.getBoolean(LocalStorageManager.PREF_HAS_SETUP) && !Utility.isWorkProfileAvailable(this)) {
            mStartSetup.launch(null);
        } else {
            bindServices();
        }
    }

    private void setupCb(Boolean result) {
        if (result)
            init();
        else
            finish();
    }

    private void bindServices() {
        // Bind to the service provided by this app in main user
        // The service in main profile doesn't need to be foreground
        // because this activity will hold a ServiceConnection to the service
        ((ShelterApplication) getApplication()).bindShelterService(new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                mServiceMain = IShelterService.Stub.asInterface(service);
                tryStartWorkService();
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
                // dummy
            }
        }, false);
    }

    private void tryStartWorkService() {
        // Send a dummy intent to the work profile first
        // to determine if work mode is enabled and we CAN start something in that profile.
        // If work mode is disabled when starting this app, we will receive RESULT_CANCELED
        // in the activity result, and we can then prompt the user to enable it
        Intent intent = new Intent(DummyActivity.TRY_START_SERVICE);
        intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            Utility.transferIntentToProfile(this, intent);
        } catch (IllegalStateException e) {
            // This exception implies a missing work profile, NOT a disabled work profile:
            // it has been removed from the system settings, so go through the setup again
            mStorage.setBoolean(LocalStorageManager.PREF_HAS_SETUP, false);
            mStartSetup.launch(null);
            return;
        }
        mTryStartWorkService.launch(intent);
    }

    private void tryStartWorkServiceCb(ActivityResult result) {
        if (result.getResultCode() == RESULT_OK) {
            // RESULT_OK is from DummyActivity. The work profile is enabled!
            Intent intent = new Intent(DummyActivity.START_SERVICE);
            intent.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
            Utility.transferIntentToProfile(this, intent);
            mBindWorkService.launch(intent);
        } else {
            showSpaceOff();
        }
    }

    private void bindWorkServiceCb(ActivityResult result) {
        if (result.getResultCode() == RESULT_OK && result.getData() != null) {
            Bundle extra = result.getData().getBundleExtra("extra");
            mServiceWork = IShelterService.Stub.asInterface(extra.getBinder("service"));
            registerStartActivityProxies();
            startKiller();
            mStarting = true;
            refresh(true);
        } else {
            showSpaceOff();
        }
    }

    private void showSpaceOff() {
        mMessage.showAction(R.string.space_off_title, R.string.space_off_text, R.string.retry, this::init);
        showPage(R.id.page_message);
    }

    private void startKiller() {
        // Start the sticky KillerService to kill the ShelterService
        // for us when we are removed from tasks
        // This is a dirty hack because no lifecycle events will be
        // called when task is removed from recents
        Intent intent = new Intent(this, KillerService.class);
        Bundle bundle = new Bundle();
        bundle.putBinder("main", mServiceMain.asBinder());
        bundle.putBinder("work", mServiceWork.asBinder());
        intent.putExtra("extra", bundle);
        startService(intent);
    }

    // ==== Lists ====

    // Reload the apps of both profiles, and optionally go to the home page when done
    private void refresh(boolean goHome) {
        try {
            mServiceWork.getApps(new IGetAppsCallback.Stub() {
                @Override
                public void callback(List<ApplicationInfoWrapper> copies) throws RemoteException {
                    mServiceMain.getApps(new IGetAppsCallback.Stub() {
                        @Override
                        public void callback(List<ApplicationInfoWrapper> apps) {
                            List<ApplicationInfoWrapper> shownCopies = userApps(copies);
                            // Skip apps without an icon to open, such as keyboards and plug-ins
                            List<ApplicationInfoWrapper> shownApps = userApps(apps).stream()
                                    .filter((app) -> getPackageManager()
                                            .getLaunchIntentForPackage(app.getPackageName()) != null)
                                    .collect(Collectors.toList());
                            runOnUiThread(() -> {
                                if (isDestroyed()) return;
                                showLists(shownCopies, shownApps);
                                if (goHome) showPage(R.id.page_home);
                                if (mStarting) {
                                    mStarting = false;
                                    showPendingCopy();
                                }
                            });
                        }
                    }, false);
                }
            }, false);
        } catch (RemoteException e) {
            showSpaceOff();
        }
    }

    private static List<ApplicationInfoWrapper> userApps(List<ApplicationInfoWrapper> apps) {
        return apps.stream()
                .filter((app) -> !app.isSystem()
                        && (app.getInfo().flags & ApplicationInfo.FLAG_INSTALLED) != 0)
                .collect(Collectors.toList());
    }

    private void showLists(List<ApplicationInfoWrapper> copies, List<ApplicationInfoWrapper> apps) {
        mCopies = copies;
        mPicker.setData(apps, copies.stream()
                .map(ApplicationInfoWrapper::getPackageName).collect(Collectors.toList()));
        updatePickerNothing();

        ViewGroup list = findViewById(R.id.home_list);
        list.removeAllViews();
        for (ApplicationInfoWrapper app : mCopies) {
            list.addView(createCopyCard(app, list));
        }
        findViewById(R.id.home_empty).setVisibility(mCopies.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void updatePickerNothing() {
        findViewById(R.id.picker_nothing).setVisibility(
                mPicker.getItemCount() == 0 ? View.VISIBLE : View.GONE);
    }

    private View createCopyCard(ApplicationInfoWrapper app, ViewGroup parent) {
        View card = LayoutInflater.from(this).inflate(R.layout.item_copy, parent, false);
        ((TextView) card.findViewById(R.id.copy_label)).setText(app.getLabel());
        loadIcon(app, (icon) -> ((ImageView) card.findViewById(R.id.copy_icon)).setImageBitmap(icon));

        TextView first = card.findViewById(R.id.copy_first);
        first.setText(getCopyName(app, false));
        first.setContentDescription(getString(R.string.open_copy, app.getLabel(), getCopyName(app, false)));
        Intent firstIntent = getPackageManager().getLaunchIntentForPackage(app.getPackageName());
        // The first copy may have been uninstalled in the meantime
        first.setEnabled(firstIntent != null);
        first.setOnClickListener((v) -> startActivity(firstIntent));

        TextView second = card.findViewById(R.id.copy_second);
        second.setText(getCopyName(app, true));
        second.setContentDescription(getString(R.string.open_copy, app.getLabel(), getCopyName(app, true)));
        second.setOnClickListener((v) -> openSecond(app.getPackageName()));

        View options = card.findViewById(R.id.copy_options);
        options.setContentDescription(getString(R.string.options_for, app.getLabel()));
        options.setOnClickListener((v) -> showOptions(app));
        return card;
    }

    private void loadIcon(ApplicationInfoWrapper app, Consumer<Bitmap> callback) {
        try {
            mServiceWork.loadIcon(app, new ILoadIconCallback.Stub() {
                @Override
                public void callback(Bitmap icon) {
                    runOnUiThread(() -> {
                        if (!isDestroyed()) callback.accept(icon);
                    });
                }
            });
        } catch (RemoteException ignored) {
            // The card is still usable without its icon
        }
    }

    // ==== Copying ====

    private void confirmCopy(ApplicationInfoWrapper app) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.confirm_copy_title, app.getLabel()))
                .setMessage(R.string.confirm_copy_text)
                .setPositiveButton(R.string.copy, (dialog, which) -> copy(app))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void copy(ApplicationInfoWrapper app) {
        mStorage.setString(LocalStorageManager.PREF_PENDING_COPY, app.getPackageName());
        try {
            mServiceWork.installApp(app, new IAppInstallCallback.Stub() {
                @Override
                public void callback(int result) {
                    runOnUiThread(() -> onCopied(app, result == RESULT_OK));
                }
            });
        } catch (RemoteException e) {
            onCopied(app, false);
        }
    }

    private void onCopied(ApplicationInfoWrapper app, boolean success) {
        // If we were restarted while the system was installing, showPendingCopy() takes over
        if (isDestroyed()) return;
        mStorage.remove(LocalStorageManager.PREF_PENDING_COPY);

        if (!success) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.copy_failed_title)
                    .setMessage(R.string.copy_failed_text)
                    .setPositiveButton(R.string.retry, (dialog, which) -> copy(app))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }

        refresh(true);
        showCopied(app);
    }

    // The system may restart us during an installation when memory is low.
    // Tell the user about the result once we are back.
    private void showPendingCopy() {
        String pending = mStorage.getString(LocalStorageManager.PREF_PENDING_COPY);
        if (pending == null) return;
        mStorage.remove(LocalStorageManager.PREF_PENDING_COPY);
        for (ApplicationInfoWrapper app : mCopies) {
            if (app.getPackageName().equals(pending)) showCopied(app);
        }
    }

    private void showCopied(ApplicationInfoWrapper app) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.copy_done_title)
                .setMessage(getString(R.string.copy_done_text, app.getLabel()))
                .setPositiveButton(R.string.open_now, (dialog, which) -> openSecond(app.getPackageName()))
                .setNegativeButton(R.string.later, null)
                .show();
    }

    private void openSecond(String packageName) {
        Intent intent = new Intent(DummyActivity.LAUNCH);
        intent.setComponent(new ComponentName(this, DummyActivity.class));
        intent.putExtra("packageName", packageName);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        DummyActivity.registerSameProcessRequest(intent);
        startActivity(intent);
    }

    // Enable the Play Store inside the second profile, for apps that insist on being installed by it
    private void openSecondPlayStore() {
        try {
            ApplicationInfo info = getPackageManager().getApplicationInfo(PLAY_STORE, 0);
            mServiceWork.installApp(new ApplicationInfoWrapper(info), new IAppInstallCallback.Stub() {
                @Override
                public void callback(int result) {
                    runOnUiThread(() -> openSecond(PLAY_STORE));
                }
            });
        } catch (PackageManager.NameNotFoundException | RemoteException | RuntimeException e) {
            Toast.makeText(this, R.string.help_play_missing, Toast.LENGTH_LONG).show();
        }
    }

    // ==== Options of a copy ====

    private void showOptions(ApplicationInfoWrapper app) {
        String[] items = {
                getString(R.string.option_names),
                getString(R.string.option_shortcut),
                getString(R.string.option_delete)
        };
        new MaterialAlertDialogBuilder(this)
                .setTitle(app.getLabel())
                .setAdapter(new ArrayAdapter<>(this, R.layout.item_option, items), (dialog, which) -> {
                    if (which == 0) editNames(app);
                    else if (which == 1) createShortcut(app);
                    else confirmDelete(app);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private static String nameKey(ApplicationInfoWrapper app, boolean second) {
        return (second ? "name_second_" : "name_first_") + app.getPackageName();
    }

    private String getCopyName(ApplicationInfoWrapper app, boolean second) {
        String name = mStorage.getString(nameKey(app, second));
        return name != null ? name : getString(second ? R.string.copy_second : R.string.copy_first);
    }

    private void editNames(ApplicationInfoWrapper app) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_names, null);
        EditText first = view.findViewById(R.id.name_first);
        EditText second = view.findViewById(R.id.name_second);
        first.setText(mStorage.getString(nameKey(app, false)));
        second.setText(mStorage.getString(nameKey(app, true)));
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.option_names)
                .setMessage(R.string.names_text)
                .setView(view)
                .setPositiveButton(R.string.save, (dialog, which) -> {
                    saveName(nameKey(app, false), first);
                    saveName(nameKey(app, true), second);
                    refresh(false);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void saveName(String key, EditText input) {
        String name = input.getText().toString().trim();
        if (name.isEmpty()) {
            mStorage.remove(key);
        } else {
            mStorage.setString(key, name);
        }
    }

    private void createShortcut(ApplicationInfoWrapper app) {
        Intent intent = new Intent(DummyActivity.PUBLIC_LAUNCH);
        intent.setComponent(new ComponentName(this, DummyActivity.class));
        intent.putExtra("packageName", app.getPackageName());
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        String name = mStorage.getString(nameKey(app, true));
        String label = name != null ? name : app.getLabel() + " 2";
        loadIcon(app, (icon) -> Utility.createLauncherShortcut(this, intent,
                Icon.createWithBitmap(icon), "copy-" + app.getPackageName(), label));
    }

    private void confirmDelete(ApplicationInfoWrapper app) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.delete_title, app.getLabel()))
                .setMessage(R.string.delete_text)
                .setPositiveButton(R.string.delete, (dialog, which) -> delete(app))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void delete(ApplicationInfoWrapper app) {
        try {
            mServiceWork.uninstallApp(app, new IAppInstallCallback.Stub() {
                @Override
                public void callback(int result) {
                    if (result != RESULT_OK) return;
                    runOnUiThread(() -> {
                        if (isDestroyed()) return;
                        mStorage.remove(nameKey(app, false));
                        mStorage.remove(nameKey(app, true));
                        Toast.makeText(MainActivity.this, R.string.delete_done, Toast.LENGTH_LONG).show();
                        refresh(false);
                    });
                }
            });
        } catch (RemoteException e) {
            showSpaceOff();
        }
    }

    // ==== Keeping the services alive ====

    boolean servicesAlive() {
        try {
            mServiceMain.ping();
        } catch (Exception e) {
            return false;
        }

        try {
            mServiceWork.ping();
        } catch (Exception e) {
            return false;
        }

        return true;
    }

    private void registerStartActivityProxies() {
        try {
            mServiceMain.setStartActivityProxy(new IStartActivityProxy.Stub() {
                @Override
                public void startActivity(Intent intent) throws RemoteException {
                    MainActivity.this.startActivity(intent);
                }
            });

            mServiceWork.setStartActivityProxy(new IStartActivityProxy.Stub() {
                @Override
                public void startActivity(Intent intent) throws RemoteException {
                    // Using the full intent may cause the package manager to
                    // fail to find the DummyActivity inside profile.
                    // Instead we try to use an empty intent with only the action
                    // and then extract the correct component name
                    Intent dummyIntent = new Intent(intent.getAction());
                    Utility.transferIntentToProfileUnsigned(MainActivity.this, dummyIntent);
                    intent.setComponent(dummyIntent.getComponent());
                    MainActivity.this.startActivity(intent);
                }
            });
        } catch (RemoteException e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mServiceMain != null && mServiceWork != null && !servicesAlive()) {
            // First, ensure that the services are killed before we restart
            // Otherwise, the system will reuse the services and the new activity
            // will end up depending on those old services that we are going to kill
            // in onDestroy()
            doOnDestroy();

            // Tell the onDestroy() logic that we are restarting. Do not kill the
            // KillerService again because the new activity will be starting a new one
            mRestarting = true;

            // Restart the activity if the services are no longer alive
            // This might be caused by KillerService being destroyed and
            // bringing all the other services with it
            Intent intent = getIntent();
            finish();
            startActivity(intent);
        } else if (mServiceMain != null && mServiceWork != null) {
            // Apps may have been installed or removed while we were away
            refresh(false);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        // DO NOT kill anything if we are restarting
        // by the time this method is called, the new
        // activity could have started those services
        // again. We will mess up the new activity
        // if we kill again.
        if (!mRestarting)
            doOnDestroy();
    }

    private void doOnDestroy() {
        // If the activity is stopped first, then kill the KillerService
        // to avoid double-free
        stopService(new Intent(this, KillerService.class));

        Utility.killShelterServices(mServiceMain, mServiceWork);
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_BACKGROUND && mServiceMain != null) {
            // We actually do not need to be in the background at all
            // (except when we are still waiting for provision to finish)
            // Just.. do not keep me at all.. please.
            // This is a dirty hack to ensure that the foreground service in work profile
            // will be killed along with this activity
            finish();
        }
    }
}
