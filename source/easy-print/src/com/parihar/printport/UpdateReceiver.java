package com.parihar.printport;

import android.content.*;
import android.content.pm.PackageInstaller;

public class UpdateReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context x, Intent i) {
        int s = i.getIntExtra(PackageInstaller.EXTRA_STATUS, 1);
        if (s == PackageInstaller.STATUS_PENDING_USER_ACTION) { Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT); if (ask != null) try { x.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (RuntimeException e) { MainActivity.updated(false); } }
        else MainActivity.updated(s == PackageInstaller.STATUS_SUCCESS);
    }
}
