package net.typeblog.shelter.ui;

import android.app.admin.DevicePolicyManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContract;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import net.typeblog.shelter.R;
import net.typeblog.shelter.receivers.ShelterDeviceAdminReceiver;
import net.typeblog.shelter.util.AuthenticationUtility;
import net.typeblog.shelter.util.Utility;

// One screen with one button, which asks the system to create the second profile
public class SetupWizardActivity extends AppCompatActivity {
    private final ActivityResultLauncher<Intent> mProvisionProfile =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), this::onProvisioned);

    private MessageView mMessage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_setup);
        MessageView.applyInsets(this);

        mMessage = new MessageView(this);
        mMessage.showAction(R.string.setup_title, R.string.setup_text, R.string.setup_start, this::provision);
        mMessage.showNote(R.string.setup_note);
    }

    private void provision() {
        DevicePolicyManager manager = getSystemService(DevicePolicyManager.class);
        if (!manager.isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)) {
            showFailed();
            return;
        }

        mMessage.showProgress(R.string.setup_wait_title, R.string.setup_wait_text);

        // A key left from an earlier profile would make the new one reject our requests
        AuthenticationUtility.reset();

        Intent intent = new Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE);
        intent.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_ENCRYPTION, true);
        intent.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
                new ComponentName(getApplicationContext(), ShelterDeviceAdminReceiver.class));
        try {
            mProvisionProfile.launch(intent);
        } catch (ActivityNotFoundException e) {
            showFailed();
        }
    }

    private void onProvisioned(ActivityResult result) {
        // The system returns only after FinalizeActivity has run inside the new profile
        if (result.getResultCode() == RESULT_OK && Utility.isWorkProfileAvailable(this)) {
            setResult(RESULT_OK);
            finish();
        } else {
            showFailed();
        }
    }

    private void showFailed() {
        mMessage.showAction(R.string.setup_failed_title, R.string.setup_failed_text, R.string.retry, this::provision);
    }

    public static class SetupContract extends ActivityResultContract<Void, Boolean> {
        @NonNull
        @Override
        public Intent createIntent(@NonNull Context context, Void input) {
            return new Intent(context, SetupWizardActivity.class);
        }

        @Override
        public Boolean parseResult(int resultCode, @Nullable Intent intent) {
            return resultCode == RESULT_OK;
        }
    }
}
