use crate::model::{
    Baseline, Candidate, CandidateResult, Outcome, Phase, ProgressSnapshot, SearchConfig,
    SearchResult, SiteState,
};
use crate::probe::{self, ProbeSettings, SiteProbeResult};
use std::collections::HashSet;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};

const DEAD_SITE_AFTER_CANDIDATES: u32 = 8;
const MAX_CONSECUTIVE_START_FAILURES: u32 = 3;

pub trait ProbeHost {
    fn next_port(&mut self) -> Option<u16>;
    fn start_engine(&mut self, arguments: &[String], port: u16) -> bool;
    fn stop_engine(&mut self);
    fn is_cancelled(&mut self) -> bool;
    fn progress(&mut self, snapshot: &ProgressSnapshot);
}

pub fn required_sites(available: usize) -> i32 {
    if available == 0 {
        return 0;
    }
    let quorum = (available * 2 + 2) / 3;
    quorum.max(2).min(available) as i32
}

fn available_sites(
    baseline: &Baseline,
    ever_passed: &[bool],
    fail_streak: &[u32],
    total: usize,
) -> usize {
    (0..total)
        .filter(|index| {
            baseline.states.get(*index).copied().unwrap_or(false)
                || ever_passed.get(*index).copied().unwrap_or(false)
                || fail_streak.get(*index).copied().unwrap_or(0) < DEAD_SITE_AFTER_CANDIDATES
        })
        .count()
}

fn sorted_candidates(config: &SearchConfig) -> Vec<Candidate> {
    let mut seen = HashSet::new();
    let mut candidates: Vec<Candidate> = config
        .candidates
        .iter()
        .filter(|candidate| seen.insert(candidate.arguments.join("\u{1f}")))
        .cloned()
        .collect();
    candidates.sort_by(|left, right| {
        let left_history = config.history.get(&left.id);
        let right_history = config.history.get(&right.id);
        let left_rank = history_rank(left_history);
        let right_rank = history_rank(right_history);
        let left_score = left_history.map(|entry| entry.score).unwrap_or(0);
        let right_score = right_history.map(|entry| entry.score).unwrap_or(0);
        let left_latency = left_history
            .map(|entry| entry.latency_ms)
            .unwrap_or(u64::MAX);
        let right_latency = right_history
            .map(|entry| entry.latency_ms)
            .unwrap_or(u64::MAX);
        let left_degraded = left_history.map(|entry| entry.degraded).unwrap_or(i32::MAX);
        let right_degraded = right_history
            .map(|entry| entry.degraded)
            .unwrap_or(i32::MAX);
        right_rank
            .cmp(&left_rank)
            .then_with(|| right_score.cmp(&left_score))
            .then_with(|| left_degraded.cmp(&right_degraded))
            .then_with(|| left_latency.cmp(&right_latency))
            .then_with(|| left.cost.cmp(&right.cost))
            .then_with(|| left.id.cmp(&right.id))
    });
    candidates
}

fn history_rank(entry: Option<&crate::model::HistoryEntry>) -> i32 {
    match entry {
        Some(entry) if entry.score > 0 => 2,
        Some(_) => 0,
        None => 1,
    }
}

struct SearchState {
    phase: Phase,
    candidate_index: i32,
    candidate_total: i32,
    candidate_id: Option<String>,
    candidate_started: Option<Instant>,
    candidate_elapsed_ms: u64,
    candidate_outcome: Option<Outcome>,
    candidate_degraded: i32,
    site_states: Vec<SiteState>,
    sites_passed: i32,
    site_total: i32,
    baseline: Option<Baseline>,
    best: Option<CandidateResult>,
    completed: i32,
    good: i32,
    partial: i32,
    failed: i32,
    required: i32,
    is_running: bool,
    full_analysis: bool,
    cancelled: bool,
    started: Instant,
}

impl SearchState {
    fn new(config: &SearchConfig, candidate_total: usize) -> Self {
        let total = config.sites.len();
        Self {
            phase: Phase::Baseline,
            candidate_index: 0,
            candidate_total: candidate_total as i32,
            candidate_id: None,
            candidate_started: None,
            candidate_elapsed_ms: 0,
            candidate_outcome: None,
            candidate_degraded: 0,
            site_states: vec![SiteState::Pending; total],
            sites_passed: 0,
            site_total: total as i32,
            baseline: None,
            best: None,
            completed: 0,
            good: 0,
            partial: 0,
            failed: 0,
            required: required_sites(total),
            is_running: true,
            full_analysis: config.full_analysis,
            cancelled: false,
            started: Instant::now(),
        }
    }

    fn begin_candidate(
        &mut self,
        index: usize,
        candidate: &Candidate,
        active: &[usize],
        required: i32,
    ) {
        self.phase = Phase::Candidates;
        self.candidate_index = index as i32 + 1;
        self.candidate_id = Some(candidate.id.clone());
        self.candidate_started = Some(Instant::now());
        self.candidate_elapsed_ms = 0;
        self.candidate_outcome = None;
        self.candidate_degraded = 0;
        self.site_states = vec![SiteState::Fail; self.site_total as usize];
        for site in active {
            if let Some(state) = self.site_states.get_mut(*site) {
                *state = SiteState::Pending;
            }
        }
        self.sites_passed = 0;
        self.required = required;
    }

    fn site_done(&mut self, index: usize, result: &SiteProbeResult, baseline: &Baseline) {
        if let Some(state) = self.site_states.get_mut(index) {
            *state = if result.passed {
                SiteState::Pass
            } else {
                SiteState::Fail
            };
        }
        if result.passed {
            self.sites_passed += 1;
        } else if baseline.states.get(index).copied().unwrap_or(false) {
            self.candidate_degraded += 1;
        }
        if let Some(started) = self.candidate_started {
            self.candidate_elapsed_ms = started.elapsed().as_millis().min(u64::MAX as u128) as u64;
        }
    }

    fn finish_candidate(&mut self, result: &CandidateResult) {
        self.completed += 1;
        self.candidate_outcome = Some(result.outcome);
        match result.outcome {
            Outcome::Good => self.good += 1,
            Outcome::Partial => self.partial += 1,
            Outcome::Failed => self.failed += 1,
        }
        if self
            .best
            .as_ref()
            .map(|best| result.is_better_than(best))
            .unwrap_or(true)
        {
            self.best = Some(result.clone());
        }
        self.candidate_started = None;
    }

    fn snapshot(&self) -> ProgressSnapshot {
        let baseline_passed = self
            .baseline
            .as_ref()
            .map(|baseline| baseline.passed)
            .unwrap_or(0);
        ProgressSnapshot {
            phase: self.phase,
            candidate_index: self.candidate_index,
            candidate_total: self.candidate_total,
            candidate_id: self.candidate_id.clone(),
            candidate_elapsed_ms: self.candidate_elapsed_ms,
            candidate_outcome: self.candidate_outcome,
            candidate_degraded: self.candidate_degraded,
            site_states: self.site_states.clone(),
            sites_passed: self.sites_passed,
            site_total: self.site_total,
            baseline_states: self
                .baseline
                .as_ref()
                .map(|baseline| baseline.states.clone())
                .unwrap_or_default(),
            baseline_passed: self.baseline.as_ref().map(|_| baseline_passed),
            baseline_available: self
                .baseline
                .as_ref()
                .map(|baseline| baseline.available)
                .unwrap_or(false),
            best_id: self.best.as_ref().map(|best| best.id.clone()),
            best_passed: self.best.as_ref().map(|best| best.passed).unwrap_or(0),
            best_total: self
                .best
                .as_ref()
                .map(|best| best.total)
                .unwrap_or(self.site_total),
            best_degraded: self.best.as_ref().map(|best| best.degraded).unwrap_or(0),
            best_latency_ms: self.best.as_ref().map(|best| best.latency_ms).unwrap_or(0),
            best_outcome: self.best.as_ref().map(|best| best.outcome),
            completed_candidates: self.completed,
            good_candidates: self.good,
            partial_candidates: self.partial,
            failed_candidates: self.failed,
            required_sites: self.required,
            is_running: self.is_running,
            full_analysis: self.full_analysis,
            cancelled: self.cancelled,
            elapsed_ms: self.started.elapsed().as_millis().min(u64::MAX as u128) as u64,
        }
    }
}

pub fn search(config: &SearchConfig, host: &mut dyn ProbeHost) -> SearchResult {
    if let Err(error) = config.validate() {
        return SearchResult::failure(error);
    }
    let started = Instant::now();
    let candidates = sorted_candidates(config);
    let mut state = SearchState::new(config, candidates.len());
    let cancel = AtomicBool::new(false);
    let baseline = resolve_baseline(config, host, &cancel, &mut state);
    if host.is_cancelled() {
        return cancelled_result(config, state, baseline, started);
    }
    state.baseline = Some(baseline.clone());
    state.site_states = vec![SiteState::Pending; config.sites.len()];
    state.sites_passed = 0;
    state.phase = Phase::Candidates;
    state.required = candidate_quorum(
        config,
        &baseline,
        &vec![false; config.sites.len()],
        &vec![0; config.sites.len()],
    );
    host.progress(&state.snapshot());

    let settings = ProbeSettings {
        requests: config.requests,
        timeout: Duration::from_millis(config.timeout_ms.max(250)),
        min_bytes: config.min_bytes,
        max_bytes: config.max_bytes.max(config.min_bytes),
    };
    let mut ever_passed = vec![false; config.sites.len()];
    let mut fail_streak = vec![0_u32; config.sites.len()];
    let mut results = Vec::new();
    let mut fatal_error: Option<String> = None;
    let mut consecutive_start_failures = 0_u32;

    for (index, candidate) in candidates.iter().enumerate() {
        if host.is_cancelled() {
            state.cancelled = true;
            break;
        }
        let active = active_sites(config, &baseline, &ever_passed, &fail_streak);
        let required = candidate_quorum(config, &baseline, &ever_passed, &fail_streak);
        let port = match host.next_port() {
            Some(port) => port,
            None => {
                fatal_error = Some("не удалось получить свободный порт".to_string());
                break;
            }
        };
        state.begin_candidate(index, candidate, &active, required);
        host.progress(&state.snapshot());

        let candidate_started = Instant::now();
        if !host.start_engine(&candidate.arguments, port) {
            if host.is_cancelled() {
                state.cancelled = true;
                break;
            }
            consecutive_start_failures += 1;
            let result = CandidateResult {
                id: candidate.id.clone(),
                passed: 0,
                total: config.sites.len() as i32,
                rescued: 0,
                preserved: 0,
                degraded: 0,
                failed_sites: config.sites.len() as i32,
                latency_ms: candidate_started
                    .elapsed()
                    .as_millis()
                    .min(u64::MAX as u128) as u64,
                outcome: Outcome::Failed,
                arguments: candidate.arguments.clone(),
            };
            state.finish_candidate(&result);
            results.push(result);
            host.progress(&state.snapshot());
            if consecutive_start_failures >= MAX_CONSECUTIVE_START_FAILURES {
                fatal_error = Some("не удалось запустить ByeByeDPI для проверки".to_string());
                break;
            }
            continue;
        }
        consecutive_start_failures = 0;

        let agent = match probe::build_agent(Some(port), settings.timeout) {
            Ok(agent) => Arc::new(agent),
            Err(error) => {
                host.stop_engine();
                fatal_error = Some(error);
                break;
            }
        };
        let mut active_sites_urls = Vec::with_capacity(active.len());
        for site in &active {
            if let Some(url) = config.sites.get(*site) {
                active_sites_urls.push(url.clone());
            }
        }
        let abort = AtomicBool::new(false);
        let active_count = active.len();
        let baseline_reachable = baseline.states.clone();
        probe::probe_sites(
            &active_sites_urls,
            config.concurrency as usize,
            Arc::clone(&agent),
            settings,
            &abort,
            |position, result| {
                let site_index = active.get(position).copied().unwrap_or(position);
                state.site_done(site_index, &result, &baseline);
                if host.is_cancelled() {
                    cancel.store(true, Ordering::Relaxed);
                    abort.store(true, Ordering::Relaxed);
                } else if !config.full_analysis {
                    let resolved = active
                        .iter()
                        .filter(|site| {
                            state
                                .site_states
                                .get(**site)
                                .copied()
                                .unwrap_or(SiteState::Fail)
                                != SiteState::Pending
                        })
                        .count();
                    let baseline_pending = active
                        .iter()
                        .filter(|site| {
                            baseline_reachable.get(**site).copied().unwrap_or(false)
                                && state
                                    .site_states
                                    .get(**site)
                                    .copied()
                                    .unwrap_or(SiteState::Fail)
                                    == SiteState::Pending
                        })
                        .count();
                    let remaining = active_count.saturating_sub(resolved) as i32;
                    let quorum_possible = state.sites_passed + remaining >= state.required;
                    let quorum_reached = state.sites_passed >= state.required
                        && state.candidate_degraded == 0
                        && baseline_pending == 0;
                    if quorum_reached || !quorum_possible {
                        abort.store(true, Ordering::Relaxed);
                    }
                }
                host.progress(&state.snapshot());
            },
        );
        host.stop_engine();

        if cancel.load(Ordering::Relaxed) || host.is_cancelled() {
            state.cancelled = true;
            break;
        }

        let mut rescued = 0;
        let mut preserved = 0;
        let mut degraded = 0;
        let mut failed_sites = 0;
        for site_index in 0..config.sites.len() {
            let site_state = state
                .site_states
                .get(site_index)
                .copied()
                .unwrap_or(SiteState::Fail);
            let baseline_passed = baseline.states.get(site_index).copied().unwrap_or(false);
            match site_state {
                SiteState::Pass => {
                    ever_passed[site_index] = true;
                    fail_streak[site_index] = 0;
                    if baseline_passed {
                        preserved += 1;
                    } else {
                        rescued += 1;
                    }
                }
                SiteState::Fail => {
                    fail_streak[site_index] = fail_streak[site_index].saturating_add(1);
                    if baseline_passed {
                        degraded += 1;
                    } else {
                        failed_sites += 1;
                    }
                }
                SiteState::Pending => {}
            }
        }
        let passed = state.sites_passed;
        let outcome = if passed >= required && degraded == 0 {
            Outcome::Good
        } else if passed > 0 {
            Outcome::Partial
        } else {
            Outcome::Failed
        };
        let result = CandidateResult {
            id: candidate.id.clone(),
            passed,
            total: config.sites.len() as i32,
            rescued,
            preserved,
            degraded,
            failed_sites,
            latency_ms: candidate_started
                .elapsed()
                .as_millis()
                .min(u64::MAX as u128) as u64,
            outcome,
            arguments: candidate.arguments.clone(),
        };
        state.finish_candidate(&result);
        let stop_early = !config.full_analysis && outcome == Outcome::Good;
        results.push(result);
        host.progress(&state.snapshot());
        if stop_early {
            break;
        }
    }

    state.is_running = false;
    state.cancelled = state.cancelled || host.is_cancelled();
    state.phase = Phase::Finished;
    host.stop_engine();
    host.progress(&state.snapshot());

    let winner = state
        .best
        .clone()
        .filter(|candidate| candidate.passed > 0 && !state.cancelled);
    let error = if state.cancelled {
        None
    } else if let Some(error) = fatal_error {
        Some(error)
    } else if winner.is_none() {
        Some("стратегии не прошли проверку на тестовых сайтах".to_string())
    } else {
        None
    };
    SearchResult {
        ok: winner.is_some() && !state.cancelled,
        cancelled: state.cancelled,
        error,
        winner,
        candidates: results,
        baseline: Some(baseline),
        required_sites: state.required,
        elapsed_ms: started.elapsed().as_millis().min(u64::MAX as u128) as u64,
    }
}

fn active_sites(
    config: &SearchConfig,
    baseline: &Baseline,
    ever_passed: &[bool],
    fail_streak: &[u32],
) -> Vec<usize> {
    if config.full_analysis {
        return (0..config.sites.len()).collect();
    }
    (0..config.sites.len())
        .filter(|index| {
            baseline.states.get(*index).copied().unwrap_or(false)
                || ever_passed.get(*index).copied().unwrap_or(false)
                || fail_streak.get(*index).copied().unwrap_or(0) < DEAD_SITE_AFTER_CANDIDATES
        })
        .collect()
}

fn candidate_quorum(
    config: &SearchConfig,
    baseline: &Baseline,
    ever_passed: &[bool],
    fail_streak: &[u32],
) -> i32 {
    if config.full_analysis {
        return required_sites(config.sites.len());
    }
    required_sites(available_sites(
        baseline,
        ever_passed,
        fail_streak,
        config.sites.len(),
    ))
}

fn resolve_baseline(
    config: &SearchConfig,
    host: &mut dyn ProbeHost,
    cancel: &AtomicBool,
    state: &mut SearchState,
) -> Baseline {
    let timeout = Duration::from_millis(config.timeout_ms.clamp(500, 3000));
    let settings = ProbeSettings {
        requests: 2,
        timeout,
        min_bytes: config.min_bytes,
        max_bytes: config.max_bytes.max(config.min_bytes),
    };
    state.phase = Phase::Baseline;
    state.is_running = true;
    state.site_states = vec![SiteState::Pending; config.sites.len()];
    state.baseline = Some(Baseline::from_states(vec![false; config.sites.len()]));
    state.sites_passed = 0;
    host.progress(&state.snapshot());

    let mut states = vec![false; config.sites.len()];
    if let Ok(agent) = probe::build_agent(None, timeout) {
        let agent = Arc::new(agent);
        probe::probe_sites(
            &config.sites,
            config.concurrency as usize,
            agent,
            settings,
            cancel,
            |index, result| {
                if let Some(slot) = states.get_mut(index) {
                    *slot = result.passed;
                }
                if let Some(slot) = state.site_states.get_mut(index) {
                    *slot = if result.passed {
                        SiteState::Pass
                    } else {
                        SiteState::Fail
                    };
                }
                state.sites_passed = states.iter().filter(|passed| **passed).count() as i32;
                state.baseline = Some(Baseline::from_states(states.clone()));
                if host.is_cancelled() {
                    cancel.store(true, Ordering::Relaxed);
                }
                host.progress(&state.snapshot());
            },
        );
    }
    let baseline = Baseline::from_states(states);
    state.baseline = Some(baseline.clone());
    host.progress(&state.snapshot());
    baseline
}

fn cancelled_result(
    config: &SearchConfig,
    mut state: SearchState,
    baseline: Baseline,
    started: Instant,
) -> SearchResult {
    state.is_running = false;
    state.phase = Phase::Finished;
    state.cancelled = true;
    state.baseline = Some(baseline.clone());
    SearchResult {
        ok: false,
        cancelled: true,
        error: None,
        winner: None,
        candidates: Vec::new(),
        baseline: Some(baseline),
        required_sites: required_sites(config.sites.len()),
        elapsed_ms: started.elapsed().as_millis().min(u64::MAX as u128) as u64,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::HistoryEntry;
    use std::collections::HashMap;

    fn candidate(id: &str, cost: u32) -> Candidate {
        Candidate {
            id: id.to_string(),
            cost,
            arguments: vec![format!("--{id}")],
        }
    }

    fn config(candidates: Vec<Candidate>, history: HashMap<String, HistoryEntry>) -> SearchConfig {
        SearchConfig {
            version: 1,
            requests: 2,
            timeout_ms: 1000,
            concurrency: 2,
            min_bytes: 1024,
            max_bytes: 65536,
            sites: vec!["https://example.com".to_string()],
            candidates,
            full_analysis: false,
            history,
        }
    }

    fn result(id: &str, passed: i32, degraded: i32, outcome: Outcome) -> CandidateResult {
        CandidateResult {
            id: id.to_string(),
            passed,
            total: 6,
            rescued: passed,
            preserved: 0,
            degraded,
            failed_sites: 0,
            latency_ms: 1000,
            outcome,
            arguments: Vec::new(),
        }
    }

    #[test]
    fn quorum_requires_two_thirds_but_never_all_sites() {
        assert_eq!(required_sites(0), 0);
        assert_eq!(required_sites(1), 1);
        assert_eq!(required_sites(2), 2);
        assert_eq!(required_sites(3), 2);
        assert_eq!(required_sites(4), 3);
        assert_eq!(required_sites(5), 4);
        assert_eq!(required_sites(6), 4);
    }

    #[test]
    fn history_moves_known_candidates_to_the_front() {
        let mut history = HashMap::new();
        history.insert(
            "second".to_string(),
            HistoryEntry {
                score: 6,
                latency_ms: 900,
                degraded: 0,
            },
        );
        let ordered = sorted_candidates(&config(
            vec![candidate("first", 1), candidate("second", 2)],
            history,
        ));
        assert_eq!(ordered[0].id, "second");
    }

    #[test]
    fn untested_candidates_are_preferred_over_known_failures() {
        let mut history = HashMap::new();
        history.insert(
            "failed".to_string(),
            HistoryEntry {
                score: 0,
                latency_ms: 200,
                degraded: 0,
            },
        );
        let ordered = sorted_candidates(&config(
            vec![candidate("failed", 1), candidate("untested", 2)],
            history,
        ));
        assert_eq!(ordered[0].id, "untested");
    }

    #[test]
    fn duplicate_arguments_are_tested_once() {
        let mut left = candidate("first", 1);
        let mut right = candidate("second", 2);
        left.arguments = vec!["same".to_string()];
        right.arguments = vec!["same".to_string()];
        let ordered = sorted_candidates(&config(vec![left, right], HashMap::new()));
        assert_eq!(ordered.len(), 1);
    }

    #[test]
    fn good_candidate_beats_partial_even_with_more_passed_sites() {
        let good = result("good", 4, 0, Outcome::Good);
        let partial = result("partial", 5, 1, Outcome::Partial);
        assert!(good.is_better_than(&partial));
    }

    #[test]
    fn faster_candidate_wins_when_scores_match() {
        let mut fast = result("fast", 5, 0, Outcome::Good);
        let slow = result("slow", 5, 0, Outcome::Good);
        fast.latency_ms = 400;
        assert!(fast.is_better_than(&slow));
    }

    #[test]
    fn dead_sites_shrink_the_quorum_only_after_repeated_failures() {
        let baseline = Baseline::from_states(vec![false, false, false, false, false, false]);
        let ever_passed = vec![false; 6];
        let mut fail_streak = vec![0; 6];
        assert_eq!(available_sites(&baseline, &ever_passed, &fail_streak, 6), 6);
        fail_streak[0] = DEAD_SITE_AFTER_CANDIDATES;
        fail_streak[1] = DEAD_SITE_AFTER_CANDIDATES;
        assert_eq!(available_sites(&baseline, &ever_passed, &fail_streak, 6), 4);
    }

    #[test]
    fn baseline_reachable_sites_are_never_marked_dead() {
        let baseline = Baseline::from_states(vec![true, false, false, false, false, false]);
        let ever_passed = vec![false; 6];
        let fail_streak = vec![DEAD_SITE_AFTER_CANDIDATES; 6];
        assert_eq!(available_sites(&baseline, &ever_passed, &fail_streak, 6), 1);
    }

    #[test]
    fn rescued_sites_are_active_even_after_failures() {
        let baseline = Baseline::from_states(vec![false; 6]);
        let mut ever_passed = vec![false; 6];
        ever_passed[2] = true;
        let fail_streak = vec![DEAD_SITE_AFTER_CANDIDATES; 6];
        assert_eq!(available_sites(&baseline, &ever_passed, &fail_streak, 6), 1);
    }
}
