// 从运行中的红果 App 自然请求捕获 URL + 完整头（设备画像 / 会话凭证 ground truth）
// 用法: frida -U -p <pid> -l tools/capture_session.js
var hooked = false;

function mapToObj(m) {
    var o = {};
    var it = m.keySet().iterator();
    while (it.hasNext()) {
        var k = it.next();
        var v = m.get(k);
        var sv = v ? v.toString() : null;
        if (sv && sv.charAt(0) === '[' && sv.charAt(sv.length - 1) === ']')
            sv = sv.substring(1, sv.length - 1);
        o[k.toString()] = sv;
    }
    return o;
}

function hookNP(np) {
    var ov = np.tryAddSecurityFactor.overload("java.lang.String", "java.util.Map");
    ov.implementation = function (url, headers) {
        var ret = ov.call(this, url, headers);
        try {
            var u = String(url);
            if (u.indexOf('fqnovel.com') >= 0 || u.indexOf('snssdk') >= 0 || u.indexOf('byte') >= 0) {
                var payload = { type: 'request', url: u, headers: mapToObj(headers), secured: mapToObj(ret) };
                console.log('[CAPTURE] ' + JSON.stringify(payload));
                send(payload);
            }
        } catch (e) {}
        return ret;
    };
    hooked = true;
    console.log('[+] hooked ' + np.$className + '.tryAddSecurityFactor');
}

Java.perform(function () {
    try {
        hookNP(Java.use('com.bytedance.frameworks.baselib.network.http.NetworkParams'));
    } catch (e) {
        console.log('[-] default NetworkParams not found: ' + e);
        var classes = Java.enumerateLoadedClassesSync();
        for (var i = 0; i < classes.length; i++) {
            if (classes[i].indexOf('NetworkParams') >= 0) {
                try {
                    var c = Java.use(classes[i]);
                    if (c.tryAddSecurityFactor) {
                        hookNP(c);
                        break;
                    }
                } catch (e2) {}
            }
        }
    }
    if (!hooked) console.log('[!] no tryAddSecurityFactor hook installed');
});
