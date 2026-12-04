use crate::state::AppState;
use tauri::{AppHandle, Manager};

pub fn start(app: AppHandle) {
    tauri::async_runtime::spawn(async move {
        tokio::time::sleep(std::time::Duration::from_secs(3)).await;
        loop {
            let state = app.state::<AppState>();
            if let Ok(ids) = state.store.pending_reminders() {
                if !ids.is_empty() && crate::notify::task_reminder(&app, ids.len()).is_ok() {
                    for id in ids {
                        let _ = state.store.reminder_delivered(&id);
                    }
                }
            }
            tokio::time::sleep(std::time::Duration::from_secs(15)).await;
        }
    });
}
