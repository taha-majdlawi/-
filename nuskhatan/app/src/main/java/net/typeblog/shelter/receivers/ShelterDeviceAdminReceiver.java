package net.typeblog.shelter.receivers;

import android.app.admin.DeviceAdminReceiver;

// Provisioning is finalized by FinalizeActivity, so nothing has to be done here.
// The class itself identifies us as the owner of the second profile.
public class ShelterDeviceAdminReceiver extends DeviceAdminReceiver {
}
