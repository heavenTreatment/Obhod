# Graph Report - Obhod  (2026-12-14)

## Corpus Check
- 181 files · ~101,367 words
- Verdict: corpus is large enough that graph structure adds value.
- Unclassified: 37 file(s) not represented in the graph (top: (none) 14, .xml 12, .properties 3)

## Summary
- 2693 nodes · 6066 edges · 138 communities (102 shown, 36 thin omitted)
- Extraction: 93% EXTRACTED · 7% INFERRED · 0% AMBIGUOUS · INFERRED: 399 edges (avg confidence: 0.83)
- Token cost: 0 input · 0 output

## Community Hubs (Navigation)
- Update Download Notifications
- DNS-over-HTTPS Resolver
- Async I/O & FakeTLS Obfuscation
- Rust Config Constants
- Auth Pipeline Tests
- Auto Strategy Probing
- Tunnel Benchmark Harness
- Python Stdlib Utilities
- Raw WebSocket Handshake
- TLS Client Configuration
- Event Loop Buffers
- Cloudflare Proxy Logic
- hev SOCKS5 Core Objects
- Android Logging & Validation
- ByeDPI C Helpers
- hev Config Getters
- Adaptive Navigation Shell
- Home Screen Composables
- Python Pipeline Tests
- Crypto & Bridge Streams
- JNI & CFProxy Helpers
- Proxy Wire & Media Detection
- lwIP IPv4/IPv6 Fragments
- Logs Screen Composables
- MainActivity Intent Handling
- Network Calibration
- Windows TUN & FFI Types
- hev Mapped DNS
- hev SOCKS5 UDP
- ByeDPI JNI Engine
- ByeDPI Packet Desync
- SOCKS5 UDP Session Forwarding
- Strategy Search Candidate
- Telegram Proxy JNI
- Connectivity Test Phases
- Navigation & Theming
- ByeDPI C Headers
- Diagnostic Report Model
- hev Tunnel Core
- Docker Build Cache Args
- CI Jobs Matrix
- SharedPreferences & Activity Results
- Quick Settings Tile Service
- VPN Service & Network Identity
- Packet TLS SNI Rewriting
- Python Target Helpers
- CI Steps & Secrets
- Mapped DNS Tests
- Background Process Wrapper
- Update Prompt Dialogs
- Update Repository & nZAPRET
- macOS Platform Compat
- ByeDPI Desync Transform
- nZAPRET Manager
- Crypto Keying & AES-CTR
- hev SOCKS5 TCP Client
- Python Test Bed
- hev SOCKS5 UDP Client
- hev Linux Tunnel
- Rust JNI Strategy Search
- ByeDPI JNI Logging
- CI Strategy Matrix
- Proxy & Tactic Dialogs
- macOS TUN Tunnel
- CFProxy & DC Configuration
- hev Session Tasks
- Rust Probe Sites
- tun2socks JNI Bridge
- FreeBSD TUN Tunnel
- NetBSD TUN Tunnel
- CI Build Flags
- App Log Persistence
- Probe Outcome Ranking
- Activity Diagnostic Report
- Connection Event Pool
- Rust Model Deserialize
- Lifecycle & Hooks Tests
- Native Bridge & Gradle Build
- Native Telegram Proxy
- Windows TUN Sessions
- README Architecture Concepts
- Rust Probe Agent
- Wintun C FFI
- SOCKS5 YAML Configuration
- Notification Builder
- Strategy Profiles Tests
- DC Balancer
- hev RBTree & Mapped DNS
- Wintun Driver & License
- SOCKS Request Tests
- Release Version Parsing
- hev Logging
- hev Tunnel Headers
- Telegram Proxy Config
- Python Config Builder
- DFRoot Screenshot UI
- Docker Entrypoint Routing
- Benchmark Report Renderer
- Log Masking Utilities
- App & Dependency Concepts
- Adaptive Lock Icon Foreground
- Transfer Stats
- TProxy Service Java
- GitHub Workflow Triggers
- hev Tunnel C API
- Adaptive Icon Foreground Layers
- CMake Native Targets
- Proxy Feature Flags
- ByeDPI/Tunnel Mode Concepts
- KernelSU Status Screenshot
- CI Test Strategy
- TProxy JNI Bindings
- Buffer Pool Constants
- CI Branch Env
- CI Release Job
- Launcher Icon Glyph
- Adaptive Foreground Glyph
- Launcher Icon Interpretation
- CFProxy 429 Cooldown
- Apple Static Build Script
- Apple CI Entry
- Adaptive Handle-Bag Icon
- MDPI Human Figure Icon
- XXXDPI Box Icon
- XXXDPI Foreground Layer
- Domain Pool Validation
- Run Script
- Launcher Icon Node
- Probe Module
- tgwsproxy Crate

## God Nodes (most connected - your core abstractions)
1. `DnsOverHttpsResolver` - 43 edges
2. `ByeByeDpiManager` - 43 edges
3. `with` - 42 edges
4. `LOG()` - 40 edges
5. `MainActivity` - 38 edges
6. `ObhodVpnService` - 37 edges
7. `RawWebSocket` - 36 edges
8. `WsError` - 34 edges
9. `tcp_echo()` - 29 edges
10. `TunnelTestCase` - 26 edges

## Surprising Connections (you probably didn't know these)
- `byedpi shared library` --semantically_similar_to--> `ByeDPI (pinned revision ba53229)`  [INFERRED] [semantically similar]
  core/CMakeLists.txt → third_party/README.md
- `ByeDPI SOCKS5 engine (ByeByeDPI revision)` --semantically_similar_to--> `ByeDPI (pinned revision ba53229)`  [INFERRED] [semantically similar]
  README.md → third_party/README.md
- `hev-socks5-tunnel tun2socks` --semantically_similar_to--> `hev-socks5-tunnel (VPN TUN to ByeDPI SOCKS5)`  [INFERRED] [semantically similar]
  README.md → third_party/README.md
- `tg-ws-proxy-android (Rust Telegram proxy)` --semantically_similar_to--> `tg-ws-proxy Rust crate (native/tgwsproxy)`  [INFERRED] [semantically similar]
  README.md → third_party/README.md
- `Java_com_heaventreat_obhod_bridge_NativeBridge_startTunnel()` --calls--> `hev_socks5_tunnel_main_from_file()`  [INFERRED]
  core/src/jni/tun2socks_bridge.cpp → third_party/hev-socks5-tunnel/src/hev-main.c

## Import Cycles
- 2-file cycle: `native/probe/src/lib.rs -> native/probe/src/search.rs -> native/probe/src/lib.rs`

## Hyperedges (group relationships)
- **Obhod VPN-mode DPI bypass pipeline** — readme_vpn_mode, readme_byedpi, readme_hev_socks5_tunnel, core_cmakelists_hev_tunnel, core_cmakelists_byedpi [INFERRED 0.85]
- **Wintun adapter/session packet I/O lifecycle** — third_party_hev_socks5_tunnel_third_part_wintun_readme_create_adapter, third_party_hev_socks5_tunnel_third_part_wintun_readme_start_session, third_party_hev_socks5_tunnel_third_part_wintun_readme_send_packet, third_party_hev_socks5_tunnel_third_part_wintun_readme_receive_packet [EXTRACTED 1.00]
- **hev-socks5-tunnel start/stop/stats control API** — third_party_hev_socks5_tunnel_readme_c_api, third_party_hev_socks5_tunnel_readme_main, third_party_hev_socks5_tunnel_readme_quit, third_party_hev_socks5_tunnel_readme_stats, third_party_hev_socks5_tunnel_readme_tproxy_service [EXTRACTED 1.00]
- **Visual Composition of the Padlock Symbol** — app_src_main_res_mipmap_mdpi_ic_launcher_foreground_launcher_foreground, app_src_main_res_mipmap_mdpi_ic_launcher_foreground_padlock_symbol, app_src_main_res_mipmap_mdpi_ic_launcher_foreground_shackle, app_src_main_res_mipmap_mdpi_ic_launcher_foreground_lock_body [EXTRACTED 1.00]
- **Adaptive launcher foreground composition** — app_src_main_res_mipmap_xhdpi_ic_launcher_foreground_launcher_foreground, app_src_main_res_mipmap_xhdpi_ic_launcher_foreground_padlock_glyph, app_src_main_res_mipmap_xhdpi_ic_launcher_foreground_monochrome_palette, app_src_main_res_mipmap_xhdpi_ic_launcher_foreground_adaptive_icon_safe_zone [INFERRED 0.75]
- **Launcher icon visual identity** — app_src_main_res_mipmap_xxhdpi_ic_launcher_launcher_icon, app_src_main_res_mipmap_xxhdpi_ic_launcher_monochrome_geometric_design, app_src_main_res_mipmap_xxhdpi_ic_launcher_three_part_stacked_motif [EXTRACTED 1.00]
- **Composite monochrome padlock icon design** — app_src_main_res_mipmap_xxhdpi_ic_launcher_foreground_launcher_foreground_layer, app_src_main_res_mipmap_xxhdpi_ic_launcher_foreground_padlock_motif, app_src_main_res_mipmap_xxhdpi_ic_launcher_foreground_hollow_square_body, app_src_main_res_mipmap_xxhdpi_ic_launcher_foreground_arch_shackle, app_src_main_res_mipmap_xxhdpi_ic_launcher_foreground_monochrome_palette, app_src_main_res_mipmap_xxhdpi_ic_launcher_foreground_blocky_geometry [INFERRED 0.85]
- **DFRoot primary screen composition** — screenshots_dfroot_app_bar_header, screenshots_dfroot_app_icon, screenshots_dfroot_launch_root_button, screenshots_dfroot_dark_theme [EXTRACTED 1.00]
- **KernelSU root status card elements** — screenshots_kernelsu_jailbreak_mode, screenshots_kernelsu_version, screenshots_kernelsu_user_build_badge, screenshots_kernelsu_lkm, screenshots_kernelsu_success_indicator [EXTRACTED 1.00]

## Communities (138 total, 36 thin omitted)

### Community 0 - "Update Download Notifications"
Cohesion: 0.07
Nodes (6): UpdateDownloader, UpdateDownloadReceiver, UpdateInstallFlow, UpdateInstallStatusReceiver, UpdateNotifications, UpdatePreferences

### Community 1 - "DNS-over-HTTPS Resolver"
Cohesion: 0.09
Nodes (11): DnsOverHttpsResolver, CachedAnswer, ConnectionKey, DnsHttpsConnection, DohAnswer, DohResult, Endpoint, HttpDnsResponse (+3 more)

### Community 2 - "Async I/O & FakeTLS Obfuscation"
Cohesion: 0.06
Nodes (27): log_debug(), build_server_hello(), CCS_FRAME, CLIENT_RANDOM_LEN, CLIENT_RANDOM_OFFSET, FakeTlsStream, HmacSha256, MASKING_CONNECT_TIMEOUT (+19 more)

### Community 3 - "Rust Config Constants"
Cohesion: 0.04
Nodes (53): BRIDGE_PING_INTERVAL, BRIDGE_READ_TIMEOUT, CF_WORKER_PER_DC_LIMIT, CF_WORKER_POOL_MAX_AGE, CFPROXY_429_COOLDOWN, CFPROXY_429_MAX_COOLDOWN, CFPROXY_ACTIVE_FILE_NAME, CFPROXY_CACHE_FILE_NAME (+45 more)

### Community 4 - "Auth Pipeline Tests"
Cohesion: 0.08
Nodes (12): one(), AuthTest, LoggingTest, MiscLimitsTest, TunnelDeviceTest, TcpTest, one(), recv_exact() (+4 more)

### Community 5 - "Auto Strategy Probing"
Cohesion: 0.10
Nodes (10): AutoStrategyProbe, Candidate, Config, ByeByeDpiManager, Outcome, Progress, Selection, Candidate (+2 more)

### Community 6 - "Tunnel Benchmark Harness"
Cohesion: 0.08
Nodes (20): run(), stats(), tcp_rtt(), udp_rtt(), conn_rate(), run(), run(), download() (+12 more)

### Community 7 - "Python Stdlib Utilities"
Cohesion: 0.08
Nodes (15): ensure_tools(), ensure_tunnel(), _run(), bench_modules(), functional_suite(), iter_tests(), main(), make_bed() (+7 more)

### Community 8 - "Raw WebSocket Handshake"
Cohesion: 0.13
Nodes (26): xor_mask_in_place(), build_frame(), handshake_plain(), handshake_tls(), RawWebSocket, read_frame_generic(), read_frame_match(), read_http_response() (+18 more)

### Community 9 - "TLS Client Configuration"
Cohesion: 0.07
Nodes (22): set_ws_pool_fronting_first(), ws_pool_fronting_first(), connect_fronted(), connect_one_ws(), connect_one_ws_full(), MAX_FRAME_PAYLOAD, MAX_MESSAGE_LEN, NoVerify (+14 more)

### Community 10 - "Event Loop Buffers"
Cohesion: 0.12
Nodes (35): add_event(), buff_pop(), buff_ppop(), mod_etype(), LOG(), unie(), cache_get(), connect_hook() (+27 more)

### Community 11 - "Cloudflare Proxy Logic"
Cohesion: 0.09
Nodes (33): acquire_cfproxy_attempt_slot(), cf_connect_domain(), cfproxy_429_cooldown_remaining(), cfproxy_cache_path(), CFPROXY_SEM, clear_cfproxy_429_cooldown(), decode_cf_domain(), default_cfproxy_domains() (+25 more)

### Community 12 - "hev SOCKS5 Core Objects"
Cohesion: 0.09
Nodes (25): hev_config_get_misc_tcp_buffer_size(), hev_socks5_session_tcp_class(), hev_socks5_session_tcp_construct(), hev_socks5_session_tcp_destruct(), hev_socks5_session_tcp_get_node(), hev_socks5_session_tcp_get_task(), hev_socks5_session_tcp_iface(), hev_socks5_session_tcp_new() (+17 more)

### Community 14 - "ByeDPI C Helpers"
Cohesion: 0.10
Nodes (33): add(), add_group(), clear_params(), data_from_str(), dump_all_cache(), ftob(), get_addr(), get_addr_scheme() (+25 more)

### Community 15 - "hev Config Getters"
Cohesion: 0.11
Nodes (34): hev_config_get_mapdns_cache_size(), hev_config_get_mapdns_netmask(), hev_config_get_mapdns_network(), hev_config_get_misc_connect_timeout(), hev_config_get_misc_limit_nofile(), hev_config_get_misc_log_file(), hev_config_get_misc_log_level(), hev_config_get_misc_pid_file() (+26 more)

### Community 16 - "Adaptive Navigation Shell"
Cohesion: 0.07
Nodes (10): ObhodNavigationBar(), ObhodNavigationRail(), ObhodApp(), SourceScreen(), UpdateDownloadProgress, UpdateDownloadStage, DOWNLOADING, FAILED (+2 more)

### Community 17 - "Home Screen Composables"
Cohesion: 0.10
Nodes (12): Text, AutoSelectionTaskbar(), ConnectionHero(), HomeHeader(), HomeScreen(), QuickSettingsTileButton(), SectionHeader(), SettingsCard() (+4 more)

### Community 18 - "Python Pipeline Tests"
Cohesion: 0.07
Nodes (6): PipelineTest, IcmpTest, acked(), send_and_wait(), Tunnel, TunnelTestCase

### Community 19 - "Crypto & Bridge Streams"
Cohesion: 0.11
Nodes (15): now_unix_f64(), new_aes_ctr(), TrackedStream, bridge_tcp(), bridge_tcp_stream(), bridge_ws(), bridge_ws_stream(), CfWorkerPool (+7 more)

### Community 21 - "JNI & CFProxy Helpers"
Cohesion: 0.12
Nodes (25): clear_cfproxy_429_cooldowns(), coerce_domain_list_str(), init_logging(), cstr_to_string(), FreeString(), GetSecretWithPrefix(), GetStats(), ProxyState (+17 more)

### Community 22 - "Proxy Wire & Media Detection"
Cohesion: 0.14
Nodes (17): now_monotonic(), CfWorkerEntry, connect_direct_ws(), DcSlot, is_http_transport(), is_media_int(), PoolEntry, RefillGuard (+9 more)

### Community 23 - "lwIP IPv4/IPv6 Fragments"
Cohesion: 0.08
Nodes (24): hev_config_get_tunnel_icmp(), hev_config_get_tunnel_mtu(), hev_config_get_tunnel_pre_down_script(), event_task_fini(), event_task_init(), gateway_fini(), gateway_init(), hev_socks5_tunnel_fini() (+16 more)

### Community 24 - "Logs Screen Composables"
Cohesion: 0.09
Nodes (4): EmptyLogs(), LogCard(), LogsScreen(), TransferTestOption()

### Community 26 - "Network Calibration"
Cohesion: 0.12
Nodes (20): NetworkCalibrator, Calibration, DnsComparison, ANSWERS_DIFFER_TLS_FAILED, ANSWERS_DIFFER_TLS_OK, DOH_FAILED, MATCH, SYSTEM_FAILED (+12 more)

### Community 27 - "Windows TUN & FFI Types"
Cohesion: 0.10
Nodes (19): hev_config_get_misc_wintun_ring_capacity(), hev_tunnel_close(), hev_tunnel_get_index(), hev_tunnel_open(), hev_tunnel_set_ipv4(), hev_tunnel_set_ipv6(), hev_tunnel_set_mtu(), hev_tunnel_set_state() (+11 more)

### Community 28 - "hev Mapped DNS"
Cohesion: 0.10
Nodes (21): hev_mapped_dns_class(), hev_mapped_dns_construct(), hev_mapped_dns_destruct(), hev_mapped_dns_find(), hev_mapped_dns_get(), hev_mapped_dns_handle(), hev_mapped_dns_new(), hev_mapped_dns_node_alloc() (+13 more)

### Community 29 - "hev SOCKS5 UDP"
Cohesion: 0.10
Nodes (19): hev_config_get_misc_udp_copy_buffer_nums(), hev_config_get_socks5_server(), hev_socks5_addr_get_port(), hev_socks5_session_udp_class(), hev_socks5_session_udp_construct(), hev_socks5_session_udp_fwd_b(), hev_socks5_session_udp_get_node(), hev_socks5_session_udp_get_task() (+11 more)

### Community 30 - "ByeDPI JNI Engine"
Cohesion: 0.11
Nodes (3): ByeDpiEngine, LogSink, ByeDpiEngineService

### Community 31 - "ByeDPI Packet Desync"
Cohesion: 0.14
Nodes (29): cache_add(), cancel_setup(), check_host(), check_ip(), check_l34(), check_proto_tcp(), check_round(), eq_bitlen() (+21 more)

### Community 32 - "SOCKS5 UDP Session Forwarding"
Cohesion: 0.13
Nodes (27): hev_config_get_misc_max_session_count(), hev_mapped_dns_lookup(), hev_socks5_session_terminate(), hev_socks5_session_udp_destruct(), hev_socks5_session_udp_fwd_f(), udp_recv_handler(), event_task_entry(), hev_socks5_tunnel_delete_session() (+19 more)

### Community 33 - "Strategy Search Candidate"
Cohesion: 0.13
Nodes (18): Baseline, CandidateResult, SearchResult, active_sites(), available_sites(), baseline_reachable_sites_are_never_marked_dead(), cancelled_result(), candidate_quorum() (+10 more)

### Community 34 - "Telegram Proxy JNI"
Cohesion: 0.10
Nodes (9): ensure_loaded(), Java_com_heaventreat_obhod_proxy_NativeTelegramProxy_nativeStart(), Java_com_heaventreat_obhod_proxy_NativeTelegramProxy_nativeStop(), JNI_OnLoad(), native_get_stats(), native_is_running(), native_start_service(), native_stop_service() (+1 more)

### Community 35 - "Connectivity Test Phases"
Cohesion: 0.19
Nodes (10): ConnectivitySelfTest, Phase, BODY, HTTP_HEADERS, SOCKS, TLS, SelfTestFailure, Target (+2 more)

### Community 36 - "Navigation & Theming"
Cohesion: 0.08
Nodes (5): ObhodTab, Home, Logs, Source, ObhodTheme()

### Community 38 - "Diagnostic Report Model"
Cohesion: 0.15
Nodes (7): TransferServiceStats, TransferTestSummary, ConnectionHistorySummary, ConnectionSessionReport, DiagnosticReport, DiagnosticReportData, DiagnosticReportTest

### Community 39 - "hev Tunnel Core"
Cohesion: 0.11
Nodes (9): thread_handler(), hev_socks5_tunnel_main(), hev_socks5_tunnel_main_from_file(), hev_socks5_tunnel_quit(), main(), show_help(), sig_handler(), hev_socks5_tunnel_stop() (+1 more)

### Community 40 - "Docker Build Cache Args"
Cohesion: 0.07
Nodes (27): with, arch, cache-from, cache-to, context, distribution, fetch-depth, file (+19 more)

### Community 41 - "CI Jobs Matrix"
Cohesion: 0.08
Nodes (25): name, runs-on, name, runs-on, name, runs-on, steps, jobs (+17 more)

### Community 43 - "Quick Settings Tile Service"
Cohesion: 0.12
Nodes (5): ObhodTileService, StrategyProfileOption, StrategyProfiles, QuickSettingsIntent, VpnPreferences

### Community 45 - "Packet TLS SNI Rewriting"
Cohesion: 0.18
Nodes (22): on_response(), change_tls_sni(), copy_name(), find_ext_block(), find_tls_ext_offset(), gen_rand_array(), get_http_code(), is_http_redirect() (+14 more)

### Community 46 - "Python Target Helpers"
Cohesion: 0.17
Nodes (18): blast(), h_count(), h_ctrl(), h_digest(), h_echo(), h_sink(), h_source(), main() (+10 more)

### Community 47 - "CI Steps & Secrets"
Cohesion: 0.20
Nodes (24): steps, steps, steps, steps, steps, GH_TOKEN, steps, steps (+16 more)

### Community 48 - "Mapped DNS Tests"
Cohesion: 0.13
Nodes (6): MapDnsTest, UdpTest, one(), dns_query(), _family(), udp_echo()

### Community 49 - "Background Process Wrapper"
Cohesion: 0.12
Nodes (3): Proc, Bed, sh()

### Community 52 - "macOS Platform Compat"
Cohesion: 0.12
Nodes (7): hev_socks5_session_bind(), hev_socks5_addr_from_lwip(), hev_socks5_addr_into_lwip(), run_as_daemon(), set_limit_nofile(), set_sock_mark(), set_sock_tcp_fastopen()

### Community 53 - "ByeDPI Desync Transform"
Cohesion: 0.17
Nodes (19): alloc_pktd(), desync(), desync_udp(), drop_sack(), gen_offset(), get_tcp_fake(), getTFE(), init_proto_info() (+11 more)

### Community 54 - "nZAPRET Manager"
Cohesion: 0.30
Nodes (3): NzapretManager, Outcome, ReleaseAsset

### Community 55 - "Crypto Keying & AES-CTR"
Cohesion: 0.11
Nodes (7): ZERO64, Aes256Ctr, MsgSplitter, PROTO_ABRIDGED, PROTO_INTERMEDIATE, PROTO_PADDED_INTERMEDIATE, proto_tag_to_type()

### Community 56 - "hev SOCKS5 TCP Client"
Cohesion: 0.09
Nodes (13): _HevSocks5SessionTCP, base, buffer, data, mutex, pcb, pcb_eof, queue (+5 more)

### Community 58 - "hev SOCKS5 UDP Client"
Cohesion: 0.10
Nodes (14): _HevSocks5SessionUDP, addr, base, data, frame_list, frames, mutex, pcb (+6 more)

### Community 59 - "hev Linux Tunnel"
Cohesion: 0.12
Nodes (8): hev_tunnel_add_task(), hev_tunnel_close(), hev_tunnel_del_task(), hev_tunnel_fill_vnet_hdr(), hev_tunnel_read(), hev_tunnel_read_vnet(), hev_tunnel_set_offload(), hev_tunnel_write()

### Community 60 - "Rust JNI Strategy Search"
Cohesion: 0.18
Nodes (4): failure(), Java_com_heaventreat_obhod_strategy_NativeStrategySearch_search(), JniHost, JniHost<'a, 'local>

### Community 61 - "ByeDPI JNI Logging"
Cohesion: 0.16
Nodes (6): forward_log(), Java_com_heaventreat_obhod_proxy_ByeDpiEngine_setLogSink(), Java_com_heaventreat_obhod_proxy_ByeDpiEngine_startProxy(), Java_com_heaventreat_obhod_proxy_ByeDpiEngine_stopProxy(), JNI_OnLoad(), __wrap___android_log_print()

### Community 62 - "CI Strategy Matrix"
Cohesion: 0.11
Nodes (19): if, name, needs, permissions, runs-on, name, permissions, runs-on (+11 more)

### Community 63 - "Proxy & Tactic Dialogs"
Cohesion: 0.14
Nodes (3): ProxyDialog(), ProxyValue(), TacticHelpDialog()

### Community 65 - "CFProxy & DC Configuration"
Cohesion: 0.18
Nodes (13): CF_WORKER_DOMAINS, CFPROXY, CfproxyConfig, DC_DEFAULT_IPS, DC_FAIL_UNTIL, DC_OPT, DC_OVERRIDES, DC_TEST_IPS (+5 more)

### Community 66 - "hev Session Tasks"
Cohesion: 0.17
Nodes (13): hev_config_get_mapdns_address(), hev_config_get_mapdns_port(), hev_config_get_misc_task_stack_size(), hev_socks5_session_get_node(), hev_socks5_session_idle_wait(), hev_socks5_session_run(), hev_socks5_session_set_task(), dns_recv_handler() (+5 more)

### Community 67 - "Rust Probe Sites"
Cohesion: 0.18
Nodes (5): probe_once(), probe_site(), ProbeSettings, SiteProbeResult, USER_AGENT

### Community 68 - "tun2socks JNI Bridge"
Cohesion: 0.17
Nodes (3): Java_com_heaventreat_obhod_bridge_NativeBridge_isTunnelRunning(), Java_com_heaventreat_obhod_bridge_NativeBridge_startTunnel(), Java_com_heaventreat_obhod_bridge_NativeBridge_stopTunnel()

### Community 71 - "CI Build Flags"
Cohesion: 0.12
Nodes (16): flags, mode, name, os, tool, linux, macos, name (+8 more)

### Community 73 - "Probe Outcome Ranking"
Cohesion: 0.13
Nodes (13): Outcome, Failed, Good, Partial, Phase, Baseline, Candidates, Finished (+5 more)

### Community 75 - "Connection Event Pool"
Cohesion: 0.27
Nodes (12): buff_destroy(), buff_push(), del_event(), destroy_pool(), init_pool(), loop_event(), next_event(), next_event_tv() (+4 more)

### Community 76 - "Rust Model Deserialize"
Cohesion: 0.25
Nodes (10): Candidate, HistoryEntry, SearchConfig, candidate(), config(), duplicate_arguments_are_tested_once(), history_moves_known_candidates_to_the_front(), history_rank() (+2 more)

### Community 77 - "Lifecycle & Hooks Tests"
Cohesion: 0.20
Nodes (3): HooksTest, LifecycleTest, wait_for()

### Community 79 - "Native Telegram Proxy"
Cohesion: 0.27
Nodes (3): NativeTelegramProxy, RootShell, Result

### Community 80 - "Windows TUN Sessions"
Cohesion: 0.22
Nodes (10): hev_tunnel_add_task(), hev_tunnel_del_task(), hev_tunnel_read(), hev_tunnel_write(), hev_wintun_get_last_error(), hev_wintun_session_allocate(), hev_wintun_session_get_read_wait_event(), hev_wintun_session_receive() (+2 more)

### Community 81 - "README Architecture Concepts"
Cohesion: 0.17
Nodes (13): YAML configuration (tunnel/socks5/mapdns/misc), DNS caching via dnsmasq (Docker image), IPv4/IPv6 dual-stack and TCP/UDP redirection, HevSocks5Tunnel (lightweight tun2socks), fwmark 438 / policy routing table 20, UDP-in-UDP / UDP-in-TCP fullcone relay, Bed platform API (platform/base.py), Benchmark harness (benchlib / bench_modules) (+5 more)

### Community 82 - "Rust Probe Agent"
Cohesion: 0.35
Nodes (5): build_agent(), probe_sites(), ProbeHost, resolve_baseline(), search()

### Community 83 - "Wintun C FFI"
Cohesion: 0.17
Nodes (8): BOOL, DWORD, _Return_type_success_, _TUN_SESSION, _WINTUN_ADAPTER, WINTUN_ADAPTER_HANDLE, WINTUN_LOGGER_LEVEL, WINTUN_SESSION_HANDLE

### Community 84 - "SOCKS5 YAML Configuration"
Cohesion: 0.17
Nodes (11): socks5, address, port, udp, tunnel, icmp, ipv4, ipv6 (+3 more)

### Community 88 - "hev RBTree & Mapped DNS"
Cohesion: 0.18
Nodes (9): _HevMappedDNS, base, list, mask, max, net, records, tree (+1 more)

### Community 89 - "Wintun Driver & License"
Cohesion: 0.18
Nodes (11): Wintun driver (Windows runtime), Wintun Prebuilt Binaries License (WireGuard LLC), wintun.sln build / testsigning, WintunCreateAdapter(), WintunSetLogger / WINTUN_LOGGER_LEVEL, WintunReceivePacket / WintunReleaseReceivePacket / GetReadWaitEvent, WINTUN_MIN/MAX_RING_CAPACITY ring buffer, WintunAllocateSendPacket / WintunSendPacket (+3 more)

### Community 92 - "hev Logging"
Cohesion: 0.27
Nodes (5): dup_cloexec(), hev_logger_enabled(), hev_logger_fini(), hev_logger_init(), hev_logger_log()

### Community 95 - "Python Config Builder"
Cohesion: 0.33
Nodes (4): build(), default(), dump(), _scalar()

### Community 96 - "DFRoot Screenshot UI"
Cohesion: 0.31
Nodes (9): Green app bar header, DFRoot checkerboard app icon, DFRoot title and author attribution, Centered logo above primary action, Dark theme body, DFRoot app main screen, LAUNCH ROOT button, Settings gear icon (+1 more)

### Community 97 - "Docker Entrypoint Routing"
Cohesion: 0.39
Nodes (7): config_dns_cache(), config_file(), config_route(), run(), run_dns_cache(), entrypoint.sh script, stop_dns_cache()

### Community 99 - "Log Masking Utilities"
Cohesion: 0.25
Nodes (8): android_log_line(), censor_domains(), emit(), is_likely_domain(), log_error(), log_info(), log_warn(), mask_domain()

### Community 100 - "App & Dependency Concepts"
Cohesion: 0.25
Nodes (6): KernelSU / KernelSU Next, ksud (KernelSU CLI), nZAPRET KernelSU module, Obhod (two-mode DPI bypass app), tg-ws-proxy-android (Rust Telegram proxy), tg-ws-proxy Rust crate (native/tgwsproxy)

### Community 101 - "Adaptive Lock Icon Foreground"
Cohesion: 0.33
Nodes (6): Upright arch shackle / handle, Blocky pixelated geometric minimalism, Hollow square lock body (thick black outline, white interior), Adaptive launcher icon foreground layer (ic_launcher_foreground, xxhdpi), Monochrome black-on-white palette, Padlock / lock silhouette motif

### Community 102 - "Transfer Stats"
Cohesion: 0.33
Nodes (3): human_bytes(), Stats, STATS

### Community 104 - "GitHub Workflow Triggers"
Cohesion: 0.29
Nodes (7): on, pull_request, push, release, workflow_dispatch, branches, types

### Community 105 - "hev Tunnel C API"
Cohesion: 0.33
Nodes (5): hev-socks5-tunnel C API, hev_socks5_tunnel_main(), hev_socks5_tunnel_quit(), hev_socks5_tunnel_stats() traffic statistics, TProxyStartService()

### Community 106 - "Adaptive Icon Foreground Layers"
Cohesion: 0.33
Nodes (6): Adaptive Icon Foreground Safe Zone, Launcher Foreground Layer (Adaptive Icon), Lock Body with Inner Keyhole Plate, Monochrome Dark Outline Style on Transparent Background, Padlock / Lock Symbol, Shackle (Lock Handle)

### Community 107 - "CMake Native Targets"
Cohesion: 0.40
Nodes (6): byedpi shared library, hev_socks5_tunnel_ext ExternalProject, hev_socks5_tunnel_static imported target, hev_tunnel shared library (tun2socks bridge), obhod_native CMake project, telegram_proxy shared library

### Community 108 - "Proxy Feature Flags"
Cohesion: 0.33
Nodes (5): CFPROXY_ENABLED, DISABLE_SECURE, FORCE_TEST_DC, LOG_VERBOSE, PROXY_PROTOCOL

### Community 109 - "ByeDPI/Tunnel Mode Concepts"
Cohesion: 0.47
Nodes (5): ByeDPI SOCKS5 engine (ByeByeDPI revision), hev-socks5-tunnel tun2socks, ByeByeDPI strategy list, ByeDPI (pinned revision ba53229), hev-socks5-tunnel (VPN TUN to ByeDPI SOCKS5)

### Community 110 - "KernelSU Status Screenshot"
Cohesion: 0.33
Nodes (6): Jailbreak mode active ("Работает [Jailbreak mode]"), KernelSU root status home screen, LKM (Loadable Kernel Module) mode, Green circular checkmark status indicator, User build badge ("Пользовательский"), Version label ("Версия: 32680-5")

### Community 111 - "CI Test Strategy"
Cohesion: 0.33
Nodes (6): tests, fail-fast, if, name, runs-on, strategy

### Community 112 - "TProxy JNI Bindings"
Cohesion: 0.33
Nodes (3): Prebuilt Android AAR (hev.htproxy.TProxyService), System.loadLibrary("hev-socks5-tunnel"), TProxyService JNI/Kotlin binding

### Community 113 - "Buffer Pool Constants"
Cohesion: 0.40
Nodes (4): BUFFER_SIZE, POOL_SIZE, RECV_BUF, SEND_BUF

### Community 114 - "CI Branch Env"
Cohesion: 0.40
Nodes (5): BRANCH_NAME, source, env, name, runs-on

### Community 115 - "CI Release Job"
Cohesion: 0.40
Nodes (5): release, if, name, needs, runs-on

### Community 116 - "Launcher Icon Glyph"
Cohesion: 0.50
Nodes (4): Inverted-U arch / handle motif forming the upper part of the launcher glyph, App launcher icon (ic_launcher) — monochrome black geometric glyph on white square, shaped as an inverted-U arch above a rectangular base block, Minimal black-on-white geometric line-art design used as the app identity mark, Rectangular base block forming the lower part of the launcher glyph

### Community 117 - "Adaptive Foreground Glyph"
Cohesion: 0.50
Nodes (4): Adaptive icon safe-zone composition, Adaptive Launcher Foreground Layer (ic_launcher_foreground), Monochrome black-on-transparent palette, Stylized lock-like geometric glyph (cap bar, outlined shackle, outlined body)

### Community 118 - "Launcher Icon Interpretation"
Cohesion: 0.50
Nodes (4): Ambiguous symbolic referent of the icon, Obhod app launcher icon (ic_launcher.png), Monochrome geometric icon design, Three-part stacked geometric motif

### Community 119 - "CFProxy 429 Cooldown"
Cohesion: 0.50
Nodes (3): next_cfproxy_429_cooldown_delay(), Cfproxy429State, CFPROXY_429

### Community 120 - "Apple Static Build Script"
Cohesion: 0.83
Nodes (3): buildStatic(), mergeStatic(), build-apple.sh script

### Community 121 - "Apple CI Entry"
Cohesion: 0.50
Nodes (4): if, name, runs-on, apple

### Community 122 - "Adaptive Handle-Bag Icon"
Cohesion: 0.67
Nodes (3): Adaptive icon foreground safe zone and system shape masking (circle, squircle, rounded square), Stylized bag/briefcase silhouette motif — thick black outline, hollow rectangular body, short top cap and two vertical handle supports, Adaptive launcher icon foreground layer — black geometric handled-bag glyph on transparent background

### Community 123 - "MDPI Human Figure Icon"
Cohesion: 0.67
Nodes (3): Obhod App Launcher Icon (mipmap-mdpi), Monochrome Outline / Line-Art Style, Stylized Human Figure (Head and Shoulders)

### Community 124 - "XXXDPI Box Icon"
Cohesion: 0.67
Nodes (3): Box/container silhouette motif — the icon's stacked rectangles and central cutout evoke a box, parcel, bag, or mailbox, suggesting containment, delivery, or an object-based app identity, Obhod app launcher icon (ic_launcher.png, xxxhdpi) — a minimalist monochrome geometric glyph: a solid black horizontal top bar, beneath it an inverted-U arch/open rectangle forming a handle or slot, and a larger solid black base rectangle with a white rectangular cutout in its center; black shapes on a white background, reading as a stylized box/parcel/mailbox silhouette used as the app's identity on the home screen, Monochrome minimalist design — two-tone black-and-white flat geometric shapes with no gradients, shading, or color, giving a bold high-contrast mark that stays legible at small launcher sizes

### Community 125 - "XXXDPI Foreground Layer"
Cohesion: 1.00
Nodes (3): Adaptive icon safe-zone design: centered silhouette on transparent padding for system masking, Monochrome geometric mark: hollow box base, twin uprights, and top cap bar, ic_launcher_foreground — adaptive launcher icon foreground layer (xxxhdpi)

## Ambiguous Edges - Review These
- `Monochrome geometric icon design` → `Ambiguous symbolic referent of the icon`  [AMBIGUOUS]
  app/src/main/res/mipmap-xxhdpi/ic_launcher.png · relation: conceptually_related_to

## Knowledge Gaps
- **118 isolated node(s):** `SOCKS`, `TLS`, `HTTP_HEADERS`, `BODY`, `TLS_INTERFERENCE` (+113 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 747 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **36 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `ByeByeDpiManager` connect `Auto Strategy Probing` to `SharedPreferences & Activity Results`, `VPN Service & Network Identity`, `Android Logging & Validation`, `Adaptive Navigation Shell`, `Home Screen Composables`, `ByeDPI JNI Engine`?**
  _High betweenness centrality (0.069) - this node is a cross-community bridge._
- **Are the 39 inferred relationships involving `LOG()` (e.g. with `add_event()` and `buff_destroy()`) actually correct?**
  _`LOG()` has 39 INFERRED edges - model-reasoned connections that need verification._
- **What connects `SOCKS`, `TLS`, `HTTP_HEADERS` to the rest of the system?**
  _118 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `Update Download Notifications` be split into smaller, more focused modules?**
  _Cohesion score 0.0676056338028169 - nodes in this community are weakly interconnected._
- **Why does `DnsOverHttpsResolver` connect `DNS-over-HTTPS Resolver` to `Connectivity Self-Test`?**
  _High betweenness centrality (0.045) - this node is a cross-community bridge._
- **Should `DNS-over-HTTPS Resolver` be split into smaller, more focused modules?**
  _Cohesion score 0.08819538670284939 - nodes in this community are weakly interconnected._

### Low-confidence Hints
_AMBIGUOUS edges — the extractor was unsure. Verify before acting on these._

- **What is the exact relationship between `Monochrome geometric icon design` and `Ambiguous symbolic referent of the icon`?**
  _Edge tagged AMBIGUOUS (relation: conceptually_related_to) - confidence is low._