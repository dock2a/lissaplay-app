#!/bin/bash
# Instala o gravador nativo (servico em segundo plano) no projeto Android gerado.
set -e
PKG=android/app/src/main/java/com/lissaplay/iptv
mkdir -p "$PKG"
cp android-plugin/TsRecorder.java android-plugin/RecService.java android-plugin/RecReceiver.java android-plugin/DockRecPlugin.java "$PKG/"
cat > "$PKG/MainActivity.java" <<'JAVA'
package com.lissaplay.iptv;

import android.content.res.Configuration;
import android.os.Bundle;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(DockRecPlugin.class);
        super.onCreate(savedInstanceState);
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (DockRecPlugin.pipAuto) DockRecPlugin.doPip(this);
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPip, Configuration cfg) {
        super.onPictureInPictureModeChanged(inPip, cfg);
        DockRecPlugin.firePip(inPip);
    }
}
JAVA
python3 - <<'PY'
p = 'android/app/src/main/AndroidManifest.xml'
s = open(p, encoding='utf-8').read()
perms = ['FOREGROUND_SERVICE', 'FOREGROUND_SERVICE_DATA_SYNC', 'POST_NOTIFICATIONS', 'WAKE_LOCK',
         'SCHEDULE_EXACT_ALARM', 'RECEIVE_BOOT_COMPLETED', 'REQUEST_IGNORE_BATTERY_OPTIMIZATIONS']
add = ''.join('    <uses-permission android:name="android.permission.%s" />\n' % x for x in perms
              if 'android.permission.%s"' % x not in s)
s = s.replace('<application', add + '    <application', 1) if False else s
i = s.index('<manifest')
j = s.index('>', i) + 1
s = s[:j] + '\n' + add + s[j:]
comp = '''
        <service android:name=".RecService" android:exported="false" android:foregroundServiceType="dataSync" />
        <receiver android:name=".RecReceiver" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.BOOT_COMPLETED" />
            </intent-filter>
        </receiver>
'''
s = s.replace('</application>', comp + '    </application>', 1)
import re
s = re.sub(r'<activity\b(?=[^>]*MainActivity)', '<activity android:supportsPictureInPicture="true"', s, count=1)
s = s.replace('android:configChanges="', 'android:configChanges="screenSize|smallestScreenSize|screenLayout|', 1) if 'screenSize' not in s else s
open(p, 'w', encoding='utf-8').write(s)
PY
echo "Gravador nativo instalado."
