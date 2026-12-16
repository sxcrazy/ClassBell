package cn.xiaomeng.bell;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public final class AlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        int id = intent.getIntExtra("id", -1);
        if (id > 0) Alerts.deliver(context, id);
        else if (id == 0) Alerts.deliverTest(context);
    }
}
