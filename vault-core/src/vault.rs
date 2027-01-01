use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use zeroize::Zeroize;

#[derive(Serialize, Deserialize, Clone, Debug, Zeroize)]
#[zeroize(drop)]
pub struct VaultEntry {
    pub id: String,
    pub title: String,
    pub username: String,
    pub password: String,
    pub package_name: String,
    pub web_domain: String,
    pub notes: String,
    pub updated_at: i64,
    pub deleted: bool,
}

#[derive(Serialize, Deserialize, Clone, Debug, Default)]
pub struct VaultDatabase {
    pub version: u32,
    pub entries: Vec<VaultEntry>,
}

impl VaultDatabase {
    /// 智能合并外部备份：按 id 对比 updated_at 时间戳，保留最新修改
    pub fn merge_from(&mut self, incoming: VaultDatabase) -> usize {
        let mut map: HashMap<String, VaultEntry> = self
            .entries
            .drain(..)
            .map(|e| (e.id.clone(), e))
            .collect();

        let mut changed = 0;
        for item in incoming.entries {
            match map.get(&item.id) {
                Some(existing) if existing.updated_at >= item.updated_at => {}
                _ => {
                    map.insert(item.id.clone(), item);
                    changed += 1;
                }
            }
        }
        self.entries = map.into_values().collect();
        self.entries.sort_by(|a, b| b.updated_at.cmp(&a.updated_at));
        changed
    }
}
