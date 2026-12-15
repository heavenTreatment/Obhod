use serde::{Deserialize, Serialize};
use std::collections::HashMap;

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SearchConfig {
    pub version: i32,
    pub requests: u32,
    pub timeout_ms: u64,
    pub concurrency: u32,
    pub min_bytes: u64,
    pub max_bytes: u64,
    pub sites: Vec<String>,
    pub candidates: Vec<Candidate>,
    #[serde(default)]
    pub full_analysis: bool,
    #[serde(default)]
    pub history: HashMap<String, HistoryEntry>,
}

impl SearchConfig {
    pub fn validate(&self) -> Result<(), String> {
        if self.sites.is_empty() {
            return Err("no test sites".to_string());
        }
        if self.candidates.is_empty() {
            return Err("no strategies".to_string());
        }
        if self.min_bytes == 0 {
            return Err("min_bytes must be positive".to_string());
        }
        if self.max_bytes < self.min_bytes {
            return Err("max_bytes must be at least min_bytes".to_string());
        }
        Ok(())
    }
}

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Candidate {
    pub id: String,
    pub cost: u32,
    pub arguments: Vec<String>,
}

#[derive(Debug, Clone, Default, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct HistoryEntry {
    #[serde(default)]
    pub score: i32,
    #[serde(default)]
    pub latency_ms: u64,
    #[serde(default)]
    pub degraded: i32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Baseline {
    pub states: Vec<bool>,
    pub passed: i32,
    pub available: bool,
}

impl Baseline {
    pub fn from_states(states: Vec<bool>) -> Self {
        let passed = states.iter().filter(|state| **state).count() as i32;
        Self {
            available: passed > 0,
            states,
            passed,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Outcome {
    Good,
    Partial,
    Failed,
}

impl Outcome {
    pub fn rank(self) -> i32 {
        match self {
            Self::Good => 2,
            Self::Partial => 1,
            Self::Failed => 0,
        }
    }
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct CandidateResult {
    pub id: String,
    pub passed: i32,
    pub total: i32,
    pub rescued: i32,
    pub preserved: i32,
    pub degraded: i32,
    pub failed_sites: i32,
    pub latency_ms: u64,
    pub outcome: Outcome,
    pub arguments: Vec<String>,
}

impl CandidateResult {
    pub fn is_better_than(&self, other: &Self) -> bool {
        let self_key = (
            self.outcome.rank(),
            self.passed,
            -self.degraded,
            self.rescued,
            i64::MAX - self.latency_ms.min(i64::MAX as u64) as i64,
        );
        let other_key = (
            other.outcome.rank(),
            other.passed,
            -other.degraded,
            other.rescued,
            i64::MAX - other.latency_ms.min(i64::MAX as u64) as i64,
        );
        self_key > other_key
    }
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SearchResult {
    pub ok: bool,
    pub cancelled: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub error: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub winner: Option<CandidateResult>,
    pub candidates: Vec<CandidateResult>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub baseline: Option<Baseline>,
    pub required_sites: i32,
    pub elapsed_ms: u64,
}

impl SearchResult {
    pub fn failure(message: impl Into<String>) -> Self {
        Self {
            ok: false,
            cancelled: false,
            error: Some(message.into()),
            winner: None,
            candidates: Vec::new(),
            baseline: None,
            required_sites: 0,
            elapsed_ms: 0,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Phase {
    Baseline,
    Candidates,
    Finished,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum SiteState {
    Pending,
    Pass,
    Fail,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ProgressSnapshot {
    pub phase: Phase,
    pub candidate_index: i32,
    pub candidate_total: i32,
    pub candidate_id: Option<String>,
    pub candidate_elapsed_ms: u64,
    pub candidate_outcome: Option<Outcome>,
    pub candidate_degraded: i32,
    pub site_states: Vec<SiteState>,
    pub sites_passed: i32,
    pub site_total: i32,
    pub baseline_states: Vec<bool>,
    pub baseline_passed: Option<i32>,
    pub baseline_available: bool,
    pub best_id: Option<String>,
    pub best_passed: i32,
    pub best_total: i32,
    pub best_degraded: i32,
    pub best_latency_ms: u64,
    pub best_outcome: Option<Outcome>,
    pub completed_candidates: i32,
    pub good_candidates: i32,
    pub partial_candidates: i32,
    pub failed_candidates: i32,
    pub required_sites: i32,
    pub is_running: bool,
    pub full_analysis: bool,
    pub cancelled: bool,
    pub elapsed_ms: u64,
}
