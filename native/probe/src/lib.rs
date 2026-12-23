mod model;
mod probe;
mod search;

use crate::model::{ProgressSnapshot, SearchConfig, SearchResult};
use crate::search::{search, ProbeHost};
use jni::objects::{JClass, JObject, JString, JValue};
use jni::sys::jstring;
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};

// adapter ProbeHost
struct JniHost<'a, 'local> {
    env: &'a mut JNIEnv<'local>,
    host: JObject<'local>,
    error: Option<String>,
}

impl<'a, 'local> JniHost<'a, 'local> {
    fn record(&mut self, error: jni::errors::Error) {
        if self.env.exception_check().unwrap_or(false) {
            let _ = self.env.exception_describe();
            let _ = self.env.exception_clear();
        }
        if self.error.is_none() {
            self.error = Some(format!("JNI callback: {error}"));
        }
    }

    fn call_bool(&mut self, name: &str) -> bool {
        let result = self
            .env
            .call_method(&self.host, name, "()Z", &[])
            .and_then(|value| value.z());
        match result {
            Ok(value) => value,
            Err(error) => {
                self.record(error);
                false
            }
        }
    }
}

impl ProbeHost for JniHost<'_, '_> {
    fn next_port(&mut self) -> Option<u16> {
        if self.error.is_some() {
            return None;
        }
        let result = self
            .env
            .call_method(&self.host, "nextPort", "()I", &[])
            .and_then(|value| value.i());
        match result {
            Ok(port) => u16::try_from(port).ok(),
            Err(error) => {
                self.record(error);
                None
            }
        }
    }

    fn start_engine(&mut self, arguments: &[String], port: u16) -> bool {
        if self.error.is_some() {
            return false;
        }
        let host = &self.host;
        let result = self.env.with_local_frame(32, |env| {
            let string_class = env.find_class("java/lang/String")?;
            let array =
                env.new_object_array(arguments.len() as i32, string_class, JObject::null())?;
            for (index, argument) in arguments.iter().enumerate() {
                let value = env.new_string(argument)?;
                env.set_object_array_element(&array, index as i32, &value)?;
            }
            let outcome = env.call_method(
                host,
                "startEngine",
                "([Ljava/lang/String;I)Z",
                &[JValue::Object(&array), JValue::Int(port as i32)],
            )?;
            outcome.z()
        });
        match result {
            Ok(started) => started,
            Err(error) => {
                self.record(error);
                false
            }
        }
    }

    fn stop_engine(&mut self) {
        let host = &self.host;
        let result = self
            .env
            .with_local_frame(4, |env| -> jni::errors::Result<()> {
                env.call_method(host, "stopEngine", "()V", &[])?;
                Ok(())
            });
        if let Err(error) = result {
            self.record(error);
        }
    }

    fn is_cancelled(&mut self) -> bool {
        if self.error.is_some() {
            return true;
        }
        self.call_bool("isCancelled")
    }

    fn progress(&mut self, snapshot: &ProgressSnapshot) {
        if self.error.is_some() {
            return;
        }
        let payload = match serde_json::to_string(snapshot) {
            Ok(payload) => payload,
            Err(_) => return,
        };
        let host = &self.host;
        let result = self
            .env
            .with_local_frame(4, |env| -> jni::errors::Result<()> {
                let value = env.new_string(payload)?;
                env.call_method(
                    host,
                    "onProgress",
                    "(Ljava/lang/String;)V",
                    &[JValue::Object(&value)],
                )?;
                Ok(())
            });
        if let Err(error) = result {
            self.record(error);
        }
    }
}

fn failure(message: impl Into<String>) -> String {
    serde_json::to_string(&SearchResult::failure(message))
        .unwrap_or_else(|_| "{\"ok\":false,\"cancelled\":false,\"candidates\":[],\"requiredSites\":0,\"elapsedMs\":0}".to_string())
}

#[no_mangle]
pub extern "system" fn Java_com_heaventreat_obhod_strategy_NativeStrategySearch_search<'local>(
    mut env: JNIEnv<'local>,
    _class: JClass<'local>,
    config: JString<'local>,
    host: JObject<'local>,
) -> jstring {
    let config_value: String = match env.get_string(&config) {
        Ok(value) => value.into(),
        Err(_) => {
            let _ = env.exception_clear();
            return match env.new_string(failure("не удалось прочитать конфигурацию поиска"))
            {
                Ok(value) => value.into_raw(),
                Err(_) => std::ptr::null_mut(),
            };
        }
    };

    let payload = {
        let mut adapter = JniHost {
            env: &mut env,
            host,
            error: None,
        };
        let outcome = catch_unwind(AssertUnwindSafe(|| {
            let config = match serde_json::from_str::<SearchConfig>(&config_value) {
                Ok(config) => config,
                Err(error) => return failure(format!("конфигурация поиска: {error}")),
            };
            let result = search(&config, &mut adapter);
            let mut payload = match serde_json::to_string(&result) {
                Ok(payload) => payload,
                Err(error) => failure(format!("результат поиска: {error}")),
            };
            if let Some(error) = adapter.error.take() {
                payload = failure(error);
            }
            payload
        }));
        match outcome {
            Ok(payload) => payload,
            Err(panic) => {
                let message = panic
                    .downcast_ref::<&str>()
                    .map(|value| (*value).to_string())
                    .or_else(|| panic.downcast_ref::<String>().cloned())
                    .unwrap_or_else(|| "неизвестная ошибка".to_string());
                failure(format!("внутренняя ошибка поиска: {message}"))
            }
        }
    };

    match env.new_string(payload) {
        Ok(value) => value.into_raw(),
        Err(_) => {
            let _ = env.exception_clear();
            std::ptr::null_mut()
        }
    }
}
