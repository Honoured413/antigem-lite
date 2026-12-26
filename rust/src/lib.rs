use jni::objects::{JByteArray, JClass, JObject, JString, JValue};
use jni::sys::{jbyteArray, jstring};
use jni::JNIEnv;
use std::io::{BufRead, BufReader, Read, Write};
use std::process::{ChildStdin, ChildStdout, Command, Stdio};
use std::sync::Mutex;
use std::time::Duration;

static IN: Mutex<Option<ChildStdin>> = Mutex::new(None);
static OUT: Mutex<Option<ChildStdout>> = Mutex::new(None);

fn text(env: &mut JNIEnv, s: &JString) -> String {
    env.get_string(s).map(|v| v.into()).unwrap_or_default()
}

fn stream(env: &mut JNIEnv, url: &str, key: &str, body: &str, sink: &JObject) -> Result<(), String> {
    let agent = ureq::AgentBuilder::new()
        .timeout_connect(Duration::from_secs(15))
        .timeout_read(Duration::from_secs(90))
        .build();
    let res = agent.post(url)
        .set("Authorization", &format!("Bearer {key}"))
        .set("Content-Type", "application/json")
        .send_string(body)
        .map_err(|e| match e {
            ureq::Error::Status(code, r) => format!("HTTP {code}: {}", r.into_string().unwrap_or_default()),
            e => e.to_string(),
        })?;
    for line in BufReader::new(res.into_reader()).lines() {
        let line = line.map_err(|e| e.to_string())?;
        let Some(data) = line.strip_prefix("data:").map(str::trim) else { continue };
        if data == "[DONE]" { break; }
        let v: serde_json::Value = serde_json::from_str(data).unwrap_or_default();
        if let Some(msg) = v["error"]["message"].as_str() { return Err(msg.into()); }
        let Some(t) = v["choices"][0]["delta"]["content"].as_str() else { continue };
        let s = env.new_string(t).map_err(|e| e.to_string())?;
        let more = env.call_method(sink, "token", "(Ljava/lang/String;)Z", &[JValue::Object(&s)])
            .and_then(|r| r.z()).map_err(|e| e.to_string())?;
        let _ = env.delete_local_ref(s);
        if !more { break; }
    }
    Ok(())
}

#[no_mangle]
pub extern "system" fn Java_app_antigemlite_Native_chat<'a>(mut env: JNIEnv<'a>, _c: JClass<'a>,
    url: JString<'a>, key: JString<'a>, body: JString<'a>, sink: JObject<'a>) -> jstring {
    let (u, k, b) = (text(&mut env, &url), text(&mut env, &key), text(&mut env, &body));
    let err = stream(&mut env, &u, &k, &b, &sink).err().unwrap_or_default();
    env.new_string(err).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_app_antigemlite_Native_shellStart(mut env: JNIEnv, _c: JClass, home: JString) {
    let home = text(&mut env, &home);
    let child = Command::new("/system/bin/sh")
        .args(["-c", "exec /system/bin/sh 2>&1"])
        .current_dir(&home).env("HOME", &home)
        .stdin(Stdio::piped()).stdout(Stdio::piped())
        .spawn();
    if let Ok(mut c) = child {
        *IN.lock().unwrap() = c.stdin.take();
        *OUT.lock().unwrap() = c.stdout.take();
        std::thread::spawn(move || { let _ = c.wait(); });
    }
}

#[no_mangle]
pub extern "system" fn Java_app_antigemlite_Native_shellWrite(mut env: JNIEnv, _c: JClass, line: JString) {
    let line = text(&mut env, &line);
    if let Some(i) = IN.lock().unwrap().as_mut() {
        let _ = writeln!(i, "{line}");
    }
}

/// Blocks until output arrives. An empty array means the shell has exited.
#[no_mangle]
pub extern "system" fn Java_app_antigemlite_Native_shellRead(env: JNIEnv, _c: JClass) -> jbyteArray {
    let mut buf = [0u8; 4096];
    let n = OUT.lock().unwrap().as_mut().and_then(|o| o.read(&mut buf).ok()).unwrap_or(0);
    env.byte_array_from_slice(&buf[..n]).map(JByteArray::into_raw).unwrap_or(std::ptr::null_mut())
}
