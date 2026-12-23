#ifndef PHIGROS_NEXT_CHAPTER_ENGINE_H
#define PHIGROS_NEXT_CHAPTER_ENGINE_H

/* Phigros 4.1.0 (161) native Custom Chapters & Phira Custom Charts engine.
 * Written 100% fresh on audited 4.1.0 offsets (zero legacy code).
 *
 * Hooks:
 *  1. GameInformation.Awake (0x1cb9ac4) - injects custom SongsItems & edited/custom Chapters
 *  2. ChapterSelector.Start (0x1d56090) - clones ChapterInfo cards for custom chapters & applies titles
 *  3. SongsItem.GetLevelStartInfo (0x1cb8ba0) - routes custom chart/music/cover keys cleanly
 *  4. AddressableImageLoader.set_Code (0x1daf02c) & LowRes.set_Code (0x1daef28) - loads custom covers
 *  5. AddressableAudioSource.set_Clip (0x1db7c20) - decodes & plays custom song AudioClips
 *  6. TextAsset.get_text (0x3c63990) - substitutes converted Phira Format-3 JSON on play start
 */

#define CH_RVA_GAMEINFO_GET_MAIN (g_ver->eng->CH_RVA_GAMEINFO_GET_MAIN)
#define CH_RVA_GAMEINFO_AWAKE (g_ver->eng->CH_RVA_GAMEINFO_AWAKE)
#define CH_RVA_SONGBASE_MARKDIRTY (g_ver->eng->CH_RVA_SONGBASE_MARKDIRTY)
#define CH_RVA_CHSEL_START (g_ver->eng->CH_RVA_CHSEL_START)
#define CH_RVA_SONGSITEM_GETLSI (g_ver->eng->CH_RVA_SONGSITEM_GETLSI)
#define CH_RVA_IMG_CHECK_INIT (g_ver->eng->CH_RVA_IMG_CHECK_INIT)
#define CH_RVA_IMG_SET_FILE (g_ver->eng->CH_RVA_IMG_SET_FILE)
#define CH_RVA_IMG_SET_ENABLED (g_ver->eng->CH_RVA_IMG_SET_ENABLED)
#define CH_RVA_IMG_LOAD_MOVENEXT (g_ver->eng->CH_RVA_IMG_LOAD_MOVENEXT)
#define CH_RVA_IMG_SET_CODE (g_ver->eng->CH_RVA_IMG_SET_CODE)
#define CH_RVA_IMGLOW_SET_CODE (g_ver->eng->CH_RVA_IMGLOW_SET_CODE)
#define CH_RVA_IMGLOW_SET_LOWRES (g_ver->eng->CH_RVA_IMGLOW_SET_LOWRES)
#define CH_RVA_IMGLOW_SET_TRANS (g_ver->eng->CH_RVA_IMGLOW_SET_TRANS)
#define CH_RVA_AUDIO_SET_CLIP (g_ver->eng->CH_RVA_AUDIO_SET_CLIP)
#define CH_RVA_AUDIO_UPDATE (g_ver->eng->CH_RVA_AUDIO_UPDATE)
#define CH_RVA_AUDIO_SOURCE_PLAY (g_ver->eng->CH_RVA_AUDIO_SOURCE_PLAY)
#define CH_RVA_TEXTASSET_GET_TEXT (g_ver->eng->CH_RVA_TEXTASSET_GET_TEXT)

#define CH_RVA_COMP_GET_TRANSFORM (g_ver->eng->CH_RVA_COMP_GET_TRANSFORM)
#define CH_RVA_GO_GET_TRANSFORM (g_ver->eng->CH_RVA_GO_GET_TRANSFORM)
#define CH_RVA_TR_GET_CHILDCOUNT (g_ver->eng->CH_RVA_TR_GET_CHILDCOUNT)
#define CH_RVA_TR_GET_CHILD (g_ver->eng->CH_RVA_TR_GET_CHILD)
#define CH_RVA_TR_SET_SIBLING (g_ver->eng->CH_RVA_TR_SET_SIBLING)
#define CH_RVA_GO_SET_ACTIVE (g_ver->eng->CH_RVA_GO_SET_ACTIVE)
#define CH_RVA_UI_IMAGE_SET_SPRITE (g_ver->eng->CH_RVA_UI_IMAGE_SET_SPRITE)
#define CH_RVA_UI_TEXT_SET_TEXT (g_ver->eng->CH_RVA_UI_TEXT_SET_TEXT)
#define CH_RVA_AUDIOCLIP_CREATE5 (g_ver->eng->CH_RVA_AUDIOCLIP_CREATE5)
#define CH_RVA_AUDIOCLIP_SETDATA2 (g_ver->eng->CH_RVA_AUDIOCLIP_SETDATA2)
#define CH_RVA_AUDIOSRC_SET_CLIP (g_ver->eng->CH_RVA_AUDIOSRC_SET_CLIP)

#define ch_gi_awake_prefix (g_ver->eng->ch_gi_awake_prefix)
#define ch_chsel_start_prefix (g_ver->eng->ch_chsel_start_prefix)
#define ch_getlsi_prefix (g_ver->eng->ch_getlsi_prefix)
#define ch_img_setcode_prefix (g_ver->eng->ch_img_setcode_prefix)
#define ch_imglow_setcode_prefix (g_ver->eng->ch_imglow_setcode_prefix)
#define ch_imglow_setlowres_prefix (g_ver->eng->ch_imglow_setlowres_prefix)
#define ch_imglow_settrans_prefix (g_ver->eng->ch_imglow_settrans_prefix)
#define ch_img_load_movenext_prefix (g_ver->eng->ch_img_load_movenext_prefix)
#define ch_audio_setclip_prefix (g_ver->eng->ch_audio_setclip_prefix)
#define ch_audio_update_prefix (g_ver->eng->ch_audio_update_prefix)
#define ch_textasset_gettext_prefix (g_ver->eng->ch_textasset_gettext_prefix)

typedef Il2CppStringObj *(*fn_il2cpp_string_new)(const char *str);
typedef Il2CppArrayObj *(*fn_il2cpp_array_new)(void *elemClass, uintptr_t length);
typedef bool (*fn_class_is_subclass_of)(void *klass, void *parent, bool check_interfaces);
typedef void *(*fn_class_get_field_from_name)(void *klass, const char *name);
typedef size_t (*fn_field_get_offset)(void *field);
typedef const void *(*fn_class_get_method_from_name)(void *klass, const char *name, int argsCount);
typedef void *(*fn_runtime_invoke)(const void *method, void *obj, void **params, void **exc);
typedef void (*fn_gc_wbarrier_set_field)(void *obj, void **targetAddress, void *value);
typedef void *(*fn_class_get_element_class)(void *klass);

typedef void *(*fn_gi_get_main)(const void *method);
typedef void (*fn_gi_awake)(void *gi, const void *method);
typedef void (*fn_songbase_markdirty)(void *sb, const void *method);
typedef void (*fn_chsel_start)(void *cs, const void *method);
typedef void *(*fn_songsitem_getlsi)(void *si, int diffIdx, const void *method);
typedef void (*fn_img_check_init)(void *ldr, const void *method);
typedef void (*fn_img_set_file)(void *ldr, void *sp, const void *method);
typedef void (*fn_img_set_enabled)(void *ldr, bool enabled, const void *method);
typedef bool (*fn_img_load_movenext)(void *sm, const void *method);
typedef void (*fn_img_set_code)(void *ldr, Il2CppStringObj *code, const void *method);
typedef void (*fn_img_set_trans)(void *ldr, Il2CppStringObj *newCode, float transTime, const void *method);
typedef void (*fn_audio_set_clip)(void *src, Il2CppStringObj *key, const void *method);
typedef void (*fn_audio_update)(void *src, const void *method);
typedef void (*fn_audio_source_play)(void *src, const void *method);
typedef Il2CppStringObj *(*fn_textasset_gettext)(void *ta, const void *method);
typedef void *(*fn_comp_get_tr)(void *comp, const void *method);
typedef int (*fn_tr_get_childcount)(void *tr, const void *method);
typedef void *(*fn_tr_get_child)(void *tr, int idx, const void *method);
typedef void (*fn_tr_set_sibling)(void *tr, int idx, const void *method);
typedef void (*fn_go_set_active)(void *go, bool active, const void *method);
typedef void (*fn_ui_image_set_sprite)(void *img, void *sp, const void *method);
typedef void (*fn_text_set_text)(void *txt, Il2CppStringObj *val, const void *method);
typedef void *(*fn_obj_instantiate2)(void *orig, void *parent, const void *method);
typedef void *(*fn_audioclip_create5)(Il2CppStringObj *name, int lenSamples, int ch, int freq, bool stream, const void *method);
typedef bool (*fn_audioclip_setdata2)(void *clip, Il2CppArrayObj *data, int offset, const void *method);
typedef void (*fn_audiosrc_set_clip)(void *asrc, void *clip, const void *method);

static fn_gi_awake         ch_gi_awake_original;
static fn_chsel_start      ch_chsel_start_original;
static fn_songsitem_getlsi ch_getlsi_original;
static fn_img_set_code      ch_img_setcode_original;
static fn_img_set_code      ch_imglow_setcode_original;
static fn_img_set_code      ch_imglow_setlowres_original;
static fn_img_set_trans     ch_imglow_settrans_original;
static fn_img_load_movenext ch_img_load_movenext_original;
static fn_audio_set_clip    ch_audio_setclip_original;
static fn_audio_update      ch_audio_update_original;
static fn_textasset_gettext ch_textasset_gettext_original;

static fn_il2cpp_string_new          p_string_new = NULL;
static fn_il2cpp_array_new           p_array_new = NULL;
static fn_class_is_subclass_of       p_class_is_subclass_of = NULL;
static fn_class_get_field_from_name  p_class_get_field_from_name = NULL;
static fn_field_get_offset           p_field_get_offset = NULL;
static fn_class_get_method_from_name p_class_get_method_from_name = NULL;
static fn_runtime_invoke             p_runtime_invoke = NULL;
static fn_gc_wbarrier_set_field      p_gc_wbarrier_set_field = NULL;
static fn_class_get_element_class    p_class_get_element_class = NULL;

static void *cls_game_information = NULL;
static void *cls_song_base = NULL;
static void *cls_chapter_selector = NULL;
static void *cls_chapter = NULL;
static void *cls_chapter_song_info = NULL;
static void *cls_chapter_song_item = NULL;
static void *cls_songs_item = NULL;
static void *cls_chapter_info_mb = NULL;
static void *cls_ch_unlock_info = NULL;
static void *sys_type_chinfo = NULL;
static void *cls_string = NULL;
static void *cls_single = NULL;
static void *cls_tmp_text = NULL;
static void *cls_ui_text = NULL;
static fn_text_set_text p_tmp_set_text = NULL;
static const void *m_tmp_set_text = NULL;
static fn_obj_instantiate2 p_obj_inst2 = NULL;
static const void *m_obj_inst2 = NULL;
static bool ch_api_tried = false;
static bool ch_api_ok = false;
static bool ch_layout_ok = false;

static jclass g_chapter_host_cls = NULL;
static jmethodID g_decode_audio_mid = NULL;
static jmethodID g_decode_audio_sync_mid = NULL;

#define MAX_CUSTOM_SONGS 64
#define MAX_SONG_DIFFS 4
#define MAX_CHAPTER_CFGS 48
#define MAX_CHAPTER_SONGS 128
#define MAX_CHAPTER_COVERS 96

typedef struct {
    char *id;
    char *songs_id;
    char *title;
    char *composer;
    char *illustrator;
    int diff_count;
    char *diff_labels[MAX_SONG_DIFFS];
    float diff_values[MAX_SONG_DIFFS];
    char *diff_charters[MAX_SONG_DIFFS];
    char *diff_chart_paths[MAX_SONG_DIFFS];
} CustomSongRec;

typedef struct {
    char *code;
    bool built_in;
    bool hidden;
    char *title;
    char *subtitle;
    char *cover_key;
    char **song_ids;
    int song_count;
} ChapterCfgRec;

typedef struct {
    char *key;
    uint8_t *rgba;
    int w;
    int h;
    void *cached_sprite;
} CoverRec;

static pthread_mutex_t ch_lock = PTHREAD_RECURSIVE_MUTEX_INITIALIZER_NP;
static CustomSongRec ch_songs[MAX_CUSTOM_SONGS];
static int ch_song_count = 0;
static ChapterCfgRec ch_cfgs[MAX_CHAPTER_CFGS];
static int ch_cfg_count = 0;
static CoverRec ch_covers[MAX_CHAPTER_COVERS];
static int ch_cover_count = 0;
static atomic_int ch_data_rev;
static atomic_int ch_active_diff_idx;
static int ch_applied_gi_rev = 0;
static void *ch_last_gi = NULL;
/*
 * Set when chapter data is committed AFTER GameInformation.Awake already ran.
 * ch_patch_game_info is then re-driven from the Unity main thread (every hook entry + every
 * AddressableAudioSource.Update) until it succeeds, instead of silently never injecting again.
 * This is the root cause of "custom chapters sometimes don't show up".
 */
static atomic_int ch_repatch_pending;
static void *ch_cached_clip = NULL;
static char ch_cached_clip_key[128] = {0};

/*
 * Pre-decoded song audio, published by the module's sync thread from .pnxp files that were decoded
 * at "保存并应用" time. When a song has an entry here, the set_Clip hook uploads it immediately on
 * both the preview and the play path, so MediaCodec never runs on the Unity main thread.
 * Guarded by ch_lock; each record owns its pcm buffer until ch_clear_data_locked frees it.
 */
#define MAX_PREDECODED_AUDIO 64
typedef struct {
    char key[160];
    int16_t *pcm;
    size_t len;
    int rate;
    int ch;
} PredecodedAudio;
static PredecodedAudio ch_predecoded[MAX_PREDECODED_AUDIO];
static int ch_predecoded_count = 0;

static pthread_mutex_t ch_pcm_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_mutex_t ch_diag_lock = PTHREAD_MUTEX_INITIALIZER;
static char ch_diag_path[256] = {0};

static atomic_int ch_audio_req_gen;
static atomic_int ch_audio_ready_gen;
static void *ch_pending_audio_src = NULL;
static char ch_pending_audio_key[192] = {0};
static long long ch_audio_decode_ms = 0;

static int16_t *ch_stage_pcm = NULL;
static size_t ch_stage_len = 0;
static size_t ch_stage_cap = 0;
static int ch_stage_rate = 44100;
static int ch_stage_ch = 2;

static void ch_stage_clear_locked(void) {
    free(ch_stage_pcm);
    ch_stage_pcm = NULL;
    ch_stage_len = 0;
    ch_stage_cap = 0;
    ch_stage_rate = 44100;
    ch_stage_ch = 2;
}

static long long ch_now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long long) ts.tv_sec * 1000LL + (long long) (ts.tv_nsec / 1000000L);
}

static void ch_diag_log(const char *fmt, ...) {
    char msg[512];
    va_list ap;
    va_start(ap, fmt);
    vsnprintf(msg, sizeof(msg), fmt, ap);
    va_end(ap);
    LOG("%s", msg);
}

static atomic_int ch_stat_gi_patched;
static atomic_int ch_stat_songs_added;
static atomic_int ch_stat_chapters_added;
static atomic_int ch_stat_cards_cloned;
static atomic_int ch_stat_covers_applied;
static atomic_int ch_stat_audio_applied;
static atomic_int ch_stat_charts_swapped;

static void ch_get_diag(char *out, size_t cap) {
    if (!out || cap == 0) return;
    snprintf(out, cap,
             "rev=%d cfg=%d song=%d | GI=%d(+%d曲,+%d章) UI卡=%d 图=%d 音=%d 谱=%d api=%d/%d",
             atomic_load_explicit(&ch_data_rev, memory_order_relaxed),
             ch_cfg_count, ch_song_count,
             atomic_load_explicit(&ch_stat_gi_patched, memory_order_relaxed),
             atomic_load_explicit(&ch_stat_songs_added, memory_order_relaxed),
             atomic_load_explicit(&ch_stat_chapters_added, memory_order_relaxed),
             atomic_load_explicit(&ch_stat_cards_cloned, memory_order_relaxed),
             atomic_load_explicit(&ch_stat_covers_applied, memory_order_relaxed),
             atomic_load_explicit(&ch_stat_audio_applied, memory_order_relaxed),
             atomic_load_explicit(&ch_stat_charts_swapped, memory_order_relaxed),
             ch_api_ok ? 1 : 0, ch_layout_ok ? 1 : 0);
}

static char *ch_strdup(const char *s) {
    if (!s) s = "";
    size_t n = strlen(s) + 1;
    char *p = (char *) malloc(n);
    if (p) memcpy(p, s, n);
    return p;
}

static void ch_clear_data_locked(void) {
    for (int i = 0; i < ch_song_count; i++) {
        free(ch_songs[i].id);
        free(ch_songs[i].songs_id);
        free(ch_songs[i].title);
        free(ch_songs[i].composer);
        free(ch_songs[i].illustrator);
        for (int d = 0; d < ch_songs[i].diff_count && d < MAX_SONG_DIFFS; d++) {
            free(ch_songs[i].diff_labels[d]);
            free(ch_songs[i].diff_charters[d]);
            free(ch_songs[i].diff_chart_paths[d]);
        }
    }
    ch_song_count = 0;
    for (int i = 0; i < ch_cfg_count; i++) {
        free(ch_cfgs[i].code);
        free(ch_cfgs[i].title);
        free(ch_cfgs[i].subtitle);
        free(ch_cfgs[i].cover_key);
        for (int j = 0; j < ch_cfgs[i].song_count; j++) free(ch_cfgs[i].song_ids[j]);
        free(ch_cfgs[i].song_ids);
    }
    ch_cfg_count = 0;
    for (int i = 0; i < ch_cover_count; i++) {
        free(ch_covers[i].key);
        free(ch_covers[i].rgba);
    }
    ch_cover_count = 0;
    ch_cached_clip = NULL;
    ch_cached_clip_key[0] = '\0';
    for (int i = 0; i < ch_predecoded_count; i++) {
        free(ch_predecoded[i].pcm);
        /* NULL the pointer: a later publishPredecodedAudioNative() on the same slot would
         * otherwise free() this already-released buffer again (double free -> SIGSEGV). */
        ch_predecoded[i].pcm = NULL;
        ch_predecoded[i].len = 0;
        ch_predecoded[i].key[0] = '\0';
    }
    ch_predecoded_count = 0;
    pthread_mutex_lock(&ch_pcm_lock);
    atomic_fetch_add_explicit(&ch_audio_req_gen, 1, memory_order_acq_rel);
    atomic_store_explicit(&ch_audio_ready_gen, 0, memory_order_release);
    ch_pending_audio_src = NULL;
    ch_pending_audio_key[0] = '\0';
    ch_audio_decode_ms = 0;
    ch_stage_clear_locked();
    pthread_mutex_unlock(&ch_pcm_lock);
}

static bool ch_u16_to_utf8(const Il2CppStringObj *s, char *out, size_t cap) {
    if (!s || !out || cap < 2) return false;
    size_t pos = 0;
    for (int i = 0; i < s->length && pos + 4 < cap; i++) {
        uint16_t c = s->chars[i];
        if (c < 0x80) {
            out[pos++] = (char) c;
        } else if (c < 0x800) {
            out[pos++] = (char) (0xC0 | (c >> 6));
            out[pos++] = (char) (0x80 | (c & 0x3F));
        } else {
            out[pos++] = (char) (0xE0 | (c >> 12));
            out[pos++] = (char) (0x80 | ((c >> 6) & 0x3F));
            out[pos++] = (char) (0x80 | (c & 0x3F));
        }
    }
    out[pos] = '\0';
    return true;
}

static bool ch_check_field(const char *cname, void *klass, const char *fname, size_t expected) {
    if (!klass || !p_class_get_field_from_name || !p_field_get_offset) {
        LOGE("chapter layout mismatch %s.%s got=0 want=%zx", cname, fname, expected);
        return false;
    }
    void *f = p_class_get_field_from_name(klass, fname);
    if (!f) {
        LOGE("chapter layout mismatch %s.%s got=missing want=%zx", cname, fname, expected);
        return false;
    }
    size_t got = p_field_get_offset(f);
    if (got != expected) {
        LOGE("chapter layout mismatch %s.%s got=%zx want=%zx", cname, fname, got, expected);
        return false;
    }
    return true;
}

static bool ch_ensure_api(uintptr_t base) {
    if (ch_api_tried) return ch_api_ok && ch_layout_ok;
    ch_api_tried = true;
    if (!skin_ensure_il2cpp_api(base)) return false;

    void *h = dlopen("libil2cpp.so", RTLD_NOW | RTLD_NOLOAD);
    p_string_new                 = (fn_il2cpp_string_new) skin_resolve_il2cpp_sym(base, h, "il2cpp_string_new");
    p_array_new                  = (fn_il2cpp_array_new) skin_resolve_il2cpp_sym(base, h, "il2cpp_array_new");
    p_class_is_subclass_of       = (fn_class_is_subclass_of) skin_resolve_il2cpp_sym(base, h, "il2cpp_class_is_subclass_of");
    p_class_get_field_from_name  = (fn_class_get_field_from_name) skin_resolve_il2cpp_sym(base, h, "il2cpp_class_get_field_from_name");
    p_field_get_offset           = (fn_field_get_offset) skin_resolve_il2cpp_sym(base, h, "il2cpp_field_get_offset");
    p_class_get_method_from_name = (fn_class_get_method_from_name) skin_resolve_il2cpp_sym(base, h, "il2cpp_class_get_method_from_name");
    p_runtime_invoke             = (fn_runtime_invoke) skin_resolve_il2cpp_sym(base, h, "il2cpp_runtime_invoke");
    p_gc_wbarrier_set_field      = (fn_gc_wbarrier_set_field) skin_resolve_il2cpp_sym(base, h, "il2cpp_gc_wbarrier_set_field");
    p_class_get_element_class    = (fn_class_get_element_class) skin_resolve_il2cpp_sym(base, h, "il2cpp_class_get_element_class");
    if (h) dlclose(h);

    if (!p_string_new || !p_array_new || !p_runtime_invoke || !p_class_get_method_from_name
        || !p_class_get_field_from_name || !p_field_get_offset) {
        LOGE("chapter il2cpp API missing (str=%p arr=%p inv=%p m=%p f=%p off=%p)",
             (void *) p_string_new, (void *) p_array_new, (void *) p_runtime_invoke,
             (void *) p_class_get_method_from_name, (void *) p_class_get_field_from_name,
             (void *) p_field_get_offset);
        ch_api_ok = false;
        ch_layout_ok = false;
        return false;
    }

    cls_game_information  = skin_find_class("", "GameInformation");
    cls_song_base         = skin_find_class("", "SongBase");
    cls_chapter_selector  = skin_find_class("", "ChapterSelector");
    cls_chapter           = skin_find_class("", "Chapter");
    cls_chapter_song_info = skin_find_class("", "ChapterSongInfo");
    cls_chapter_song_item = skin_find_class("", "ChapterSongItem");
    cls_songs_item        = skin_find_class("", "SongsItem");
    cls_chapter_info_mb   = skin_find_class("", "ChapterInfo");
    cls_ch_unlock_info    = skin_find_class("", "ChapterSelectorUnlockInfo");
    cls_string            = skin_find_class("System", "String");
    cls_single            = skin_find_class("System", "Single");
    cls_tmp_text          = skin_find_class("TMPro", "TMP_Text");
    cls_ui_text           = skin_find_class("UnityEngine.UI", "Text");

    if (cls_chapter_info_mb) {
        void *t = p_class_get_type(cls_chapter_info_mb);
        if (t) sys_type_chinfo = p_type_get_object(t);
    }

    /* Validate all required managed field offsets at runtime before touching any objects */
    bool ok = true;
    ok &= ch_check_field("GameInformation", cls_game_information, "chapters", 0xe0);
    ok &= ch_check_field("GameInformation", cls_game_information, "song", 0xe8);
    ok &= ch_check_field("GameInformation", cls_game_information, "levelStartInfo", 0x30);
    ok &= ch_check_field("SongBase", cls_song_base, "extraSongs", 0x18);
    ok &= ch_check_field("SongsItem", cls_songs_item, "songsId", 0x10);
    ok &= ch_check_field("SongsItem", cls_songs_item, "levels", 0x50);
    ok &= ch_check_field("SongsItem", cls_songs_item, "unlockInfo", 0x60);
    ok &= ch_check_field("SongsItem", cls_songs_item, "isCnLimited", 0x78);
    ok &= ch_check_field("Chapter", cls_chapter, "chapterCode", 0x10);
    ok &= ch_check_field("Chapter", cls_chapter, "songInfo", 0x18);
    ok &= ch_check_field("Chapter", cls_chapter, "unlockInfo", 0x20);
    ok &= ch_check_field("ChapterSongInfo", cls_chapter_song_info, "songs", 0x28);
    ok &= ch_check_field("ChapterSongItem", cls_chapter_song_item, "songsId", 0x10);
    ok &= ch_check_field("ChapterSongItem", cls_chapter_song_item, "unlockType", 0x18);
    ok &= ch_check_field("ChapterInfo", cls_chapter_info_mb, "chapterCode", 0x20);
    ok &= ch_check_field("ChapterInfo", cls_chapter_info_mb, "unlockInfo", 0x30);
    ok &= ch_check_field("ChapterInfo", cls_chapter_info_mb, "cover", 0x50);
    ok &= ch_check_field("ChapterInfo", cls_chapter_info_mb, "coverBlur", 0x58);
    ok &= ch_check_field("ChapterInfo", cls_chapter_info_mb, "locked", 0x68);
    ok &= ch_check_field("ChapterInfo", cls_chapter_info_mb, "moreInfo", 0x78);
    ok &= ch_check_field("ChapterInfo", cls_chapter_info_mb, "banner", 0x80);
    ok &= ch_check_field("ChapterInfo", cls_chapter_info_mb, "title", 0x88);
    ok &= ch_check_field("ChapterInfo", cls_chapter_info_mb, "subTitle", 0x90);
    if (cls_ch_unlock_info) {
        ok &= ch_check_field("ChapterSelectorUnlockInfo", cls_ch_unlock_info, "unlockMode", 0x10);
    }
    ok &= ch_check_field("ChapterSelector", cls_chapter_selector, "_chapterInfos", 0x20);
    ok &= ch_check_field("ChapterSelector", cls_chapter_selector, "chapterPanel", 0x38);
    ch_layout_ok = ok;
    if (!ch_layout_ok) {
        ch_api_ok = false;
        return false;
    }

    /* Resolve TMPro.TMP_Text.set_text(String) dynamically */
    if (cls_tmp_text) {
        void *iter = NULL;
        const void *m;
        while ((m = p_class_get_methods(cls_tmp_text, &iter)) != NULL) {
            const char *mn = p_method_get_name(m);
            if (mn && strcmp(mn, "set_text") == 0 && p_method_get_param_count(m) == 1) {
                p_tmp_set_text = (fn_text_set_text) ((const Il2CppMethodInfoHead *) m)->methodPointer;
                m_tmp_set_text = m;
                break;
            }
        }
    }

    /* Resolve UnityEngine.Object.Instantiate(Object, Transform) dynamically */
    void *cls_uobj = skin_find_class("UnityEngine", "Object");
    if (cls_uobj) {
        void *iter = NULL;
        const void *m;
        while ((m = p_class_get_methods(cls_uobj, &iter)) != NULL) {
            const char *mn = p_method_get_name(m);
            if (!mn || strcmp(mn, "Instantiate") != 0 || p_method_get_param_count(m) != 2) continue;
            char *t0 = p_type_get_name(p_method_get_param(m, 0));
            char *t1 = p_type_get_name(p_method_get_param(m, 1));
            bool match = (t0 && strstr(t0, "Object") && t1 && strstr(t1, "Transform"));
            if (p_il2cpp_free) {
                if (t0) p_il2cpp_free(t0);
                if (t1) p_il2cpp_free(t1);
            }
            if (match) {
                p_obj_inst2 = (fn_obj_instantiate2) ((const Il2CppMethodInfoHead *) m)->methodPointer;
                m_obj_inst2 = m;
                break;
            }
        }
    }

    ch_api_ok = (cls_game_information && cls_song_base && cls_chapter_selector
                 && cls_chapter && cls_chapter_song_info && cls_chapter_song_item
                 && cls_songs_item && cls_chapter_info_mb && cls_string && cls_single
                 && ch_layout_ok);
    LOG("chapter API ready=%d layout=%d wbarrier=%p inst2=%p chInfoType=%p elemFn=%p",
        ch_api_ok ? 1 : 0, ch_layout_ok ? 1 : 0, (void *) p_gc_wbarrier_set_field,
        (void *) p_obj_inst2, sys_type_chinfo, (void *) p_class_get_element_class);
    return ch_api_ok;
}

static void ch_set_any_text(uintptr_t base, void *txtObj, const char *utf8) {
    if (!txtObj || !utf8 || !skin_unity_obj_alive(txtObj) || !p_string_new) return;
    Il2CppStringObj *s = p_string_new(utf8);
    if (!s) return;
    void *klass = *(void **) txtObj;
    if (!klass) return;
    if (p_class_is_subclass_of) {
        if (cls_tmp_text && p_tmp_set_text && p_class_is_subclass_of(klass, cls_tmp_text, false)) {
            p_tmp_set_text(txtObj, s, m_tmp_set_text);
            return;
        }
        if (cls_ui_text && p_class_is_subclass_of(klass, cls_ui_text, false)) {
            fn_text_set_text uiSet = (fn_text_set_text) (base + CH_RVA_UI_TEXT_SET_TEXT);
            uiSet(txtObj, s, NULL);
            return;
        }
        return;
    }
    if (cls_ui_text && klass == cls_ui_text) {
        fn_text_set_text uiSet = (fn_text_set_text) (base + CH_RVA_UI_TEXT_SET_TEXT);
        uiSet(txtObj, s, NULL);
    } else if (cls_tmp_text && p_tmp_set_text) {
        p_tmp_set_text(txtObj, s, m_tmp_set_text);
    }
}

static inline void ch_set_ref(void *obj, void *fieldAddr, void *val) {
    if (p_gc_wbarrier_set_field && obj) {
        p_gc_wbarrier_set_field(obj, (void **) fieldAddr, val);
    } else {
        *(void **) fieldAddr = val;
    }
}

static int ch_list_count(void *list) {
    if (!list) return 0;
    int cnt = *(int32_t *) ((char *) list + 0x18);
    Il2CppArrayObj *items = *(Il2CppArrayObj **) ((char *) list + 0x10);
    if (!items || cnt <= 0) return 0;
    if ((uintptr_t) cnt > items->max_length) cnt = (int) items->max_length;
    return cnt;
}

static void *ch_list_get(void *list, int idx) {
    if (!list || idx < 0) return NULL;
    int cnt = ch_list_count(list);
    if (idx >= cnt) return NULL;
    Il2CppArrayObj *items = *(Il2CppArrayObj **) ((char *) list + 0x10);
    return items ? items->vector[idx] : NULL;
}

static bool ch_list_add(void *list, void *item) {
    if (!list || !p_class_get_method_from_name || !p_runtime_invoke) return false;
    void *klass = *(void **) list;
    if (!klass) return false;
    const void *m = p_class_get_method_from_name(klass, "Add", 1);
    if (!m) {
        LOGE("ch_list_add: Add(1) method missing");
        return false;
    }
    void *params[1] = { item };
    void *exc = NULL;
    p_runtime_invoke(m, list, params, &exc);
    if (exc) {
        LOGE("ch_list_add: exception %p", exc);
        return false;
    }
    return true;
}

static bool ch_list_clear(void *list) {
    if (!list || !p_class_get_method_from_name || !p_runtime_invoke) return false;
    void *klass = *(void **) list;
    if (!klass) return false;
    const void *m = p_class_get_method_from_name(klass, "Clear", 0);
    if (!m) {
        LOGE("ch_list_clear: Clear(0) method missing");
        return false;
    }
    void *exc = NULL;
    p_runtime_invoke(m, list, NULL, &exc);
    if (exc) {
        LOGE("ch_list_clear: exception %p", exc);
        return false;
    }
    return true;
}

static void *ch_new_list_like(void *templateList) {
    if (!templateList || !p_object_new || !p_class_get_method_from_name || !p_runtime_invoke) return NULL;
    void *klass = *(void **) templateList;
    if (!klass) return NULL;
    void *nl = p_object_new(klass);
    if (!nl) return NULL;
    const void *ctor = p_class_get_method_from_name(klass, ".ctor", 0);
    if (!ctor) {
        LOGE("ch_new_list_like: .ctor(0) missing");
        return NULL;
    }
    void *exc = NULL;
    p_runtime_invoke(ctor, nl, NULL, &exc);
    if (exc) {
        LOGE("ch_new_list_like: .ctor exception %p", exc);
        return NULL;
    }
    return nl;
}

static Il2CppArrayObj *ch_make_string_array_n(uintptr_t count, const char *val) {
    if (count == 0) count = 4;
    Il2CppArrayObj *arr = p_array_new(cls_string, count);
    if (!arr) return NULL;
    for (uintptr_t i = 0; i < count; i++) {
        ch_set_ref(arr, &arr->vector[i], p_string_new(val ? val : ""));
    }
    return arr;
}

static Il2CppArrayObj *ch_make_float_array_n(uintptr_t count, float val) {
    if (count == 0) count = 4;
    Il2CppArrayObj *arr = p_array_new(cls_single, count);
    if (!arr) return NULL;
    float *vals = (float *) arr->vector;
    for (uintptr_t i = 0; i < count; i++) {
        vals[i] = val;
    }
    return arr;
}

static void *ch_make_unlocked_info(void) {
    if (!cls_ch_unlock_info || !p_object_new || !p_string_new) return NULL;
    void *ui = p_object_new(cls_ch_unlock_info);
    if (!ui) return NULL;
    *(int32_t *) ((char *) ui + 0x10) = 0; /* unlockMode = 0 (Always unlock) */
    Il2CppStringObj *empty = p_string_new("");
    if (empty) {
        ch_set_ref(ui, (char *) ui + 0x18, empty);
        ch_set_ref(ui, (char *) ui + 0x20, empty);
        ch_set_ref(ui, (char *) ui + 0x28, empty);
        ch_set_ref(ui, (char *) ui + 0x30, empty);
        ch_set_ref(ui, (char *) ui + 0x38, empty);
    }
    return ui;
}

static void *ch_make_songs_item(void *tmplSong, const CustomSongRec *rec) {
    void *si = p_object_new(cls_songs_item);
    if (!si) return NULL;
    if (tmplSong) {
        /* Copy only scalar value-type fields safely (never raw-memcpy managed pointers) */
        memcpy((char *) si + 0x58, (char *) tmplSong + 0x58, 8);  /* previewTime, previewEndTime */
        memcpy((char *) si + 0x78, (char *) tmplSong + 0x78, 20); /* isCnLimited..differentCover */
    }
    *((uint8_t *) si + 0x78) = 0; /* isCnLimited = false */
    *((uint8_t *) si + 0x79) = 0; /* hasDifferentMusic = false */
    *((uint8_t *) si + 0x84) = 0; /* hasDifferentCover = false */

    ch_set_ref(si, (char *) si + 0x10, p_string_new(rec->songs_id));
    ch_set_ref(si, (char *) si + 0x18, p_string_new(rec->songs_id));
    ch_set_ref(si, (char *) si + 0x20, p_string_new(rec->title));
    ch_set_ref(si, (char *) si + 0x28, p_string_new(rec->title));
    ch_set_ref(si, (char *) si + 0x38, p_string_new(rec->illustrator));
    ch_set_ref(si, (char *) si + 0x48, p_string_new(rec->composer));

    int cnt = rec->diff_count;
    if (cnt < 1) cnt = 1;
    if (cnt > MAX_SONG_DIFFS) cnt = MAX_SONG_DIFFS;

    static const char *const canonLabels[4] = { "EZ", "HD", "IN", "AT" };
    int slotSrc[4] = { -1, -1, -1, -1 };
    bool srcUsed[MAX_SONG_DIFFS] = { false };
    for (int d = 0; d < cnt; d++) {
        const char *lbl = rec->diff_labels[d];
        if (!lbl || !lbl[0]) continue;
        for (int s = 0; s < 4; s++) {
            if (slotSrc[s] < 0 && strcasecmp(lbl, canonLabels[s]) == 0) {
                slotSrc[s] = d;
                srcUsed[d] = true;
                break;
            }
        }
    }
    for (int d = 0; d < cnt; d++) {
        if (srcUsed[d]) continue;
        for (int s = 0; s < 4; s++) {
            if (slotSrc[s] < 0) {
                slotSrc[s] = d;
                srcUsed[d] = true;
                break;
            }
        }
    }

    uintptr_t nDiff = 4;
    Il2CppArrayObj *levels = p_array_new(cls_string, nDiff);
    Il2CppArrayObj *diffs = p_array_new(cls_single, nDiff);
    Il2CppArrayObj *charters = p_array_new(cls_string, nDiff);
    float *diffVals = diffs ? (float *) diffs->vector : NULL;
    for (int s = 0; s < 4; s++) {
        int src = slotSrc[s] >= 0 ? slotSrc[s] : 0;
        const char *chtr = (rec->diff_charters[src] && rec->diff_charters[src][0]) ? rec->diff_charters[src] : "Phira Charter";
        float dv = rec->diff_values[src] > 0.f ? rec->diff_values[src] : 15.f;
        if (levels) ch_set_ref(levels, &levels->vector[s], p_string_new(canonLabels[s]));
        if (diffVals) diffVals[s] = dv;
        if (charters) ch_set_ref(charters, &charters->vector[s], p_string_new(chtr));
    }
    ch_set_ref(si, (char *) si + 0x50, levels);
    ch_set_ref(si, (char *) si + 0x30, diffs);
    ch_set_ref(si, (char *) si + 0x40, charters);

    if (tmplSong) {
        ch_set_ref(si, (char *) si + 0x60, *(void **) ((char *) tmplSong + 0x60));
        ch_set_ref(si, (char *) si + 0x68, *(void **) ((char *) tmplSong + 0x68));
        ch_set_ref(si, (char *) si + 0x70, *(void **) ((char *) tmplSong + 0x70));
    }
    return si;
}

static void *ch_make_chapter_song_item(void *tmplItem, const char *songsId) {
    void *item = p_object_new(cls_chapter_song_item);
    if (!item) return NULL;
    ch_set_ref(item, (char *) item + 0x10, p_string_new(songsId));
    *(int32_t *) ((char *) item + 0x18) = 0; /* unlockType = 0 (unlocked) */
    ch_set_ref(item, (char *) item + 0x20, tmplItem ? *(void **) ((char *) tmplItem + 0x20) : NULL);
    *(int32_t *) ((char *) item + 0x28) = 0; /* secretType = 0 */
    ch_set_ref(item, (char *) item + 0x30, tmplItem ? *(void **) ((char *) tmplItem + 0x30) : NULL);
    return item;
}

static bool ch_song_exists_in_base(void *songLists[4], const char *songsId) {
    for (int li = 0; li < 4; li++) {
        void *lst = songLists[li];
        int cnt = ch_list_count(lst);
        for (int j = 0; j < cnt; j++) {
            void *s = ch_list_get(lst, j);
            if (!s) continue;
            char buf[160];
            if (ch_u16_to_utf8(*(Il2CppStringObj **) ((char *) s + 0x10), buf, sizeof(buf))
                && strcmp(buf, songsId) == 0) {
                return true;
            }
        }
    }
    return false;
}

static void ch_patch_game_info(uintptr_t base, void *gi) {
    if (!gi) return;
    int rev = atomic_load_explicit(&ch_data_rev, memory_order_acquire);
    if (rev <= 0) return;
    if (gi == ch_last_gi && ch_applied_gi_rev == rev) return;

    pthread_mutex_lock(&ch_lock);
    if (!ch_ensure_api(base)) {
        pthread_mutex_unlock(&ch_lock);
        return;
    }

    /* 1. Inject custom SongsItems into GameInformation.song (SongBase @ +0xe8) */
    void *sb = *(void **) ((char *) gi + 0xe8);
    if (sb && ch_song_count > 0) {
        void *songLists[4] = {
            *(void **) ((char *) sb + 0x10), /* mainSongs */
            *(void **) ((char *) sb + 0x18), /* extraSongs */
            *(void **) ((char *) sb + 0x20), /* sideStorySongs */
            *(void **) ((char *) sb + 0x28)  /* otherSongs */
        };
        void *tmplSong = NULL;
        void *fallbackSong = NULL;
        for (int li = 0; li < 4 && !tmplSong; li++) {
            int cnt = ch_list_count(songLists[li]);
            for (int j = 0; j < cnt; j++) {
                void *s = ch_list_get(songLists[li], j);
                if (!s) continue;
                if (!fallbackSong) fallbackSong = s;
                Il2CppArrayObj *lvArr = *(Il2CppArrayObj **) ((char *) s + 0x50);
                Il2CppArrayObj *ulArr = *(Il2CppArrayObj **) ((char *) s + 0x60);
                if (lvArr && lvArr->max_length >= 4 && ulArr && ulArr->max_length >= 4) {
                    tmplSong = s;
                    break;
                }
            }
        }
        if (!tmplSong) tmplSong = fallbackSong;

        void *extraSongs = songLists[1];
        if (!extraSongs) {
            for (int li = 0; li < 4 && !extraSongs; li++) {
                if (songLists[li]) {
                    extraSongs = ch_new_list_like(songLists[li]);
                    if (extraSongs) {
                        ch_set_ref(sb, (char *) sb + 0x18, extraSongs);
                        songLists[1] = extraSongs;
                    }
                }
            }
        }
        if (extraSongs) {
            int addedSongs = 0;
            for (int i = 0; i < ch_song_count; i++) {
                if (ch_song_exists_in_base(songLists, ch_songs[i].songs_id)) continue;
                void *newSi = ch_make_songs_item(tmplSong, &ch_songs[i]);
                if (newSi && ch_list_add(extraSongs, newSi)) {
                    addedSongs++;
                }
            }
            if (addedSongs > 0 || ch_song_count > 0) {
                /* SongBase.MarkDirty() leaves allSongs (+0x30) non-null; clear all 3 caches so AllSongs rebuilds! */
                ch_set_ref(sb, (char *) sb + 0x30, NULL);
                ch_set_ref(sb, (char *) sb + 0x38, NULL);
                ch_set_ref(sb, (char *) sb + 0x40, NULL);
                fn_songbase_markdirty markDirty = (fn_songbase_markdirty) (base + CH_RVA_SONGBASE_MARKDIRTY);
                markDirty(sb, NULL);
                if (addedSongs > 0) {
                    atomic_fetch_add_explicit(&ch_stat_songs_added, addedSongs, memory_order_relaxed);
                }
                LOG("injected %d custom SongsItems into SongBase.extraSongs (all caches cleared + MarkDirty)", addedSongs);
            }
        }
    }

    /* 2. Patch GameInformation.chapters (+0xe0, Chapter[]) */
    Il2CppArrayObj *origChs = *(Il2CppArrayObj **) ((char *) gi + 0xe0);
    if (origChs && origChs->max_length > 0 && ch_cfg_count > 0) {
        void *tmplChapter = NULL;
        void *tmplSongItem = NULL;
        void *fallbackUnlock = NULL;
        void *tmplSongList = NULL;

        for (uintptr_t j = 0; j < origChs->max_length; j++) {
            void *ch = origChs->vector[j];
            if (!ch) continue;
            void *u = *(void **) ((char *) ch + 0x20);
            if (!fallbackUnlock && u) fallbackUnlock = u;

            char codeBuf[128];
            if (ch_u16_to_utf8(*(Il2CppStringObj **) ((char *) ch + 0x10), codeBuf, sizeof(codeBuf))
                && strcmp(codeBuf, "Single") == 0) {
                tmplChapter = ch;
            }
            void *csi = *(void **) ((char *) ch + 0x18);
            void *lst = csi ? *(void **) ((char *) csi + 0x28) : NULL;
            if (!tmplSongList && lst) tmplSongList = lst;
            if (!tmplSongItem && lst) {
                int cnt = ch_list_count(lst);
                for (int k = 0; k < cnt; k++) {
                    void *it = ch_list_get(lst, k);
                    if (!it) continue;
                    int ut = *(int32_t *) ((char *) it + 0x18);
                    int st = *(int32_t *) ((char *) it + 0x28);
                    if (ut == 0 && st == 0) {
                        tmplSongItem = it;
                        break;
                    }
                }
            }
        }
        if (!tmplChapter) tmplChapter = origChs->vector[0];

        /* 2a. Built-in chapter song list overrides (Clear + Add on existing List<ChapterSongItem>) */
        bool handledCfg[MAX_CHAPTER_CFGS];
        memset(handledCfg, 0, sizeof(handledCfg));
        for (int i = 0; i < ch_cfg_count && i < MAX_CHAPTER_CFGS; i++) {
            const ChapterCfgRec *cfg = &ch_cfgs[i];
            if (!cfg->built_in) continue;
            for (uintptr_t j = 0; j < origChs->max_length; j++) {
                void *ch = origChs->vector[j];
                if (!ch) continue;
                char codeBuf[128];
                if (!ch_u16_to_utf8(*(Il2CppStringObj **) ((char *) ch + 0x10), codeBuf, sizeof(codeBuf))) continue;
                if (strcmp(codeBuf, cfg->code) != 0) continue;

                void *csi = *(void **) ((char *) ch + 0x18);
                if (!csi) break;
                void *songsList = *(void **) ((char *) csi + 0x28);
                if (songsList && ch_list_clear(songsList)) {
                    for (int k = 0; k < cfg->song_count; k++) {
                        void *item = ch_make_chapter_song_item(tmplSongItem, cfg->song_ids[k]);
                        if (item) ch_list_add(songsList, item);
                    }
                }
                void *bypassList = *(void **) ((char *) csi + 0x30);
                if (bypassList && bypassList != songsList && ch_list_clear(bypassList)) {
                    for (int k = 0; k < cfg->song_count; k++) {
                        void *item = ch_make_chapter_song_item(tmplSongItem, cfg->song_ids[k]);
                        if (item) ch_list_add(bypassList, item);
                    }
                }
                handledCfg[i] = true;
                LOG("updated built-in chapter %s (%d songs)", cfg->code, cfg->song_count);
                break;
            }
        }

        /* 2b. Append newly created custom chapters (plus any built-in chapter absent from origChs) */
        if (tmplSongList) {
            void *builtNew[MAX_CHAPTER_CFGS];
            int builtCount = 0;
            void *tmplCsi = tmplChapter ? *(void **) ((char *) tmplChapter + 0x18) : NULL;
            void *tmplBanner = tmplCsi ? *(void **) ((char *) tmplCsi + 0x20) : p_string_new("");

            for (int i = 0; i < ch_cfg_count && i < MAX_CHAPTER_CFGS; i++) {
                const ChapterCfgRec *cfg = &ch_cfgs[i];
                if (handledCfg[i]) continue;
                bool exists = false;
                for (uintptr_t j = 0; j < origChs->max_length; j++) {
                    void *ch = origChs->vector[j];
                    if (!ch) continue;
                    char codeBuf[128];
                    if (ch_u16_to_utf8(*(Il2CppStringObj **) ((char *) ch + 0x10), codeBuf, sizeof(codeBuf))
                        && strcmp(codeBuf, cfg->code) == 0) {
                        exists = true;
                        break;
                    }
                }
                if (exists) continue;

                void *newCh = p_object_new(cls_chapter);
                void *newCsi = p_object_new(cls_chapter_song_info);
                void *newSongs = ch_new_list_like(tmplSongList);
                if (newCh && newCsi && newSongs) {
                    for (int k = 0; k < cfg->song_count; k++) {
                        void *item = ch_make_chapter_song_item(tmplSongItem, cfg->song_ids[k]);
                        if (item) ch_list_add(newSongs, item);
                    }
                    ch_set_ref(newCsi, (char *) newCsi + 0x10, p_string_new(cfg->title));
                    ch_set_ref(newCsi, (char *) newCsi + 0x18, p_string_new(cfg->subtitle));
                    const char *bannerTxt = (cfg->title && cfg->title[0]) ? cfg->title : cfg->code;
                    ch_set_ref(newCsi, (char *) newCsi + 0x20,
                               !cfg->built_in ? p_string_new(bannerTxt) : (tmplBanner ? tmplBanner : p_string_new("")));
                    ch_set_ref(newCsi, (char *) newCsi + 0x28, newSongs);
                    ch_set_ref(newCsi, (char *) newCsi + 0x30, newSongs);

                    void *chUnlock = ch_make_unlocked_info();
                    if (!chUnlock) {
                        chUnlock = (tmplChapter && *(void **) ((char *) tmplChapter + 0x20))
                                ? *(void **) ((char *) tmplChapter + 0x20)
                                : fallbackUnlock;
                    }
                    ch_set_ref(newCh, (char *) newCh + 0x10, p_string_new(cfg->code));
                    ch_set_ref(newCh, (char *) newCh + 0x18, newCsi);
                    ch_set_ref(newCh, (char *) newCh + 0x20, chUnlock);
                    builtNew[builtCount++] = newCh;
                }
            }

            if (builtCount > 0) {
                Il2CppArrayObj *newChs = p_array_new(cls_chapter, origChs->max_length + (uintptr_t) builtCount);
                if (newChs) {
                    for (uintptr_t j = 0; j < origChs->max_length; j++) {
                        ch_set_ref(newChs, &newChs->vector[j], origChs->vector[j]);
                    }
                    for (int k = 0; k < builtCount; k++) {
                        ch_set_ref(newChs, &newChs->vector[origChs->max_length + (uintptr_t) k], builtNew[k]);
                    }
                    ch_set_ref(gi, (char *) gi + 0xe0, newChs);
                    atomic_fetch_add_explicit(&ch_stat_chapters_added, builtCount, memory_order_relaxed);
                    LOG("injected %d custom Chapters into GameInformation.chapters (total=%lu)",
                        builtCount, (unsigned long) newChs->max_length);
                }
            }
        }
    }

    atomic_fetch_add_explicit(&ch_stat_gi_patched, 1, memory_order_relaxed);

    ch_last_gi = gi;
    ch_applied_gi_rev = rev;
    atomic_store_explicit(&ch_repatch_pending, 0, memory_order_release);
    pthread_mutex_unlock(&ch_lock);
}

/*
 * Look up a cover by key.
 *
 * Returns:
 *   - a live cached sprite: use it directly.
 *   - NULL with *outPending set: the caller must build the Unity objects OUTSIDE ch_lock
 *     (via ch_build_cover_sprite), then publish the result with ch_publish_cover_sprite.
 *
 * skin_create_tex/skin_create_sprite are Unity API calls that can take milliseconds. They
 * must never run while ch_lock is held: the Unity main thread reaches this code from the
 * image-loader hook, and the background chapter-sync thread needs the same lock, so the main
 * thread would block on a futex and the game would freeze.
 */
static void *ch_find_or_create_cover_locked(uintptr_t base, const char *exactKey,
                                            SkinSlotData *outPending, char *outKey, size_t outKeyCap) {
    (void) base;
    if (outPending) memset(outPending, 0, sizeof(*outPending));
    if (outKey && outKeyCap > 0) outKey[0] = '\0';
    if (!exactKey || !exactKey[0]) return NULL;
    for (int i = 0; i < ch_cover_count; i++) {
        if (strcmp(ch_covers[i].key, exactKey) == 0) {
            if (ch_covers[i].cached_sprite && skin_unity_obj_alive(ch_covers[i].cached_sprite)) {
                return ch_covers[i].cached_sprite;
            }
            if (outPending && ch_covers[i].rgba && ch_covers[i].w > 0 && ch_covers[i].h > 0) {
                /* Copy the pixels while the lock is held; the caller frees them after the build. */
                size_t bytes = (size_t) ch_covers[i].w * (size_t) ch_covers[i].h * 4;
                uint8_t *copy = (uint8_t *) malloc(bytes);
                if (copy) {
                    memcpy(copy, ch_covers[i].rgba, bytes);
                    outPending->rgba = copy;
                    outPending->w = ch_covers[i].w;
                    outPending->h = ch_covers[i].h;
                    outPending->raw_w = ch_covers[i].w;
                    outPending->sample_size = 1;
                    if (outKey && outKeyCap > 0) {
                        snprintf(outKey, outKeyCap, "%s", ch_covers[i].key);
                    }
                }
            }
            return NULL;
        }
    }
    return NULL;
}

static void *ch_get_or_build_cover_sprite(uintptr_t base, const char *rawKey) {
    if (!rawKey || !ch_ensure_api(base)) return NULL;
    const char *pnx = strstr(rawKey, "PNX_");
    if (!pnx) pnx = rawKey;

    /* Extract [A-Za-z0-9_-] token so suffixes like '/Illustration.png' or '.Blur' are stripped cleanly. */
    char tok[160];
    size_t tlen = 0;
    while (pnx[tlen] && tlen + 1 < sizeof(tok)) {
        unsigned char c = (unsigned char) pnx[tlen];
        if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
            || (c >= '0' && c <= '9') || c == '_' || c == '-') {
            tok[tlen++] = (char) c;
        } else {
            break;
        }
    }
    tok[tlen] = '\0';

    char lookupKey[192];
    if (strncmp(tok, "PNX_COVER_", 10) == 0) {
        snprintf(lookupKey, sizeof(lookupKey), "%s", tok);
    } else if (strncmp(tok, "PNX_SONG_", 9) == 0) {
        snprintf(lookupKey, sizeof(lookupKey), "PNX_COVER_SONG_%s", tok + 9);
    } else if (strncmp(tok, "PNX_CH_", 7) == 0) {
        snprintf(lookupKey, sizeof(lookupKey), "PNX_COVER_CH_%s", tok + 7);
    } else {
        snprintf(lookupKey, sizeof(lookupKey), "%s", tok);
    }

    /*
     * Phase 1 (under ch_lock): resolve which cover key applies and snapshot its pixels.
     * No Unity API call happens here.
     */
    char pendingKey[192];
    SkinSlotData pending;
    memset(&pending, 0, sizeof(pending));
    pendingKey[0] = '\0';

    pthread_mutex_lock(&ch_lock);
    void *found = ch_find_or_create_cover_locked(base, lookupKey, &pending, pendingKey, sizeof(pendingKey));
    if (!found && strcmp(lookupKey, tok) != 0) {
        free(pending.rgba); pending.rgba = NULL; /* drop the previous candidate */
        found = ch_find_or_create_cover_locked(base, tok, &pending, pendingKey, sizeof(pendingKey));
    }

    /* If a custom chapter has no dedicated cover image, fall back to its first custom song's cover. */
    if (!found && strncmp(lookupKey, "PNX_COVER_CH_", 13) == 0) {
        char chCodeBuf[192];
        snprintf(chCodeBuf, sizeof(chCodeBuf), "PNX_CH_%s", lookupKey + 13);
        for (int ci = 0; ci < ch_cfg_count && !found; ci++) {
            if (strcmp(ch_cfgs[ci].code, tok) != 0 && strcmp(ch_cfgs[ci].code, chCodeBuf) != 0) continue;
            for (int si = 0; si < ch_cfgs[ci].song_count; si++) {
                const char *sid = ch_cfgs[ci].song_ids[si];
                if (!sid || strncmp(sid, "PNX_SONG_", 9) != 0) continue;
                char songCoverKey[192];
                snprintf(songCoverKey, sizeof(songCoverKey), "PNX_COVER_SONG_%s", sid + 9);
                free(pending.rgba); pending.rgba = NULL; /* drop the previous candidate */
                found = ch_find_or_create_cover_locked(base, songCoverKey, &pending, pendingKey, sizeof(pendingKey));
                if (found) break;
            }
            break;
        }
    }
    pthread_mutex_unlock(&ch_lock);

    /*
     * Phase 2 (no lock held): build the Unity texture/sprite. These calls are slow, and
     * running them under ch_lock used to block the Unity main thread behind the background
     * chapter-sync thread -> visible freeze (futex wait) in the game.
     */
    if (!found && pending.rgba) {
        void *tex = skin_create_tex(base, &pending);
        if (tex) {
            found = skin_create_sprite(base, tex, 0.f, 0.f, (float) pending.w, (float) pending.h, 0.5f, 0.5f, 100.f);
            if (found) {
                /* Publish the cached sprite so later lookups are instant. */
                pthread_mutex_lock(&ch_lock);
                for (int i = 0; i < ch_cover_count; i++) {
                    if (strcmp(ch_covers[i].key, pendingKey) == 0) {
                        ch_covers[i].cached_sprite = found;
                        break;
                    }
                }
                pthread_mutex_unlock(&ch_lock);
            }
        }
    }
    /* Always release the snapshot, even when a later lookup key already produced a sprite. */
    free(pending.rgba);
    pending.rgba = NULL;

    /* Fallback: crisp 64x64 deep-indigo gradient placeholder if neither chapter nor songs have covers */
    if (!found) {
        static void *fallback_sp = NULL;
        if (!fallback_sp || !skin_unity_obj_alive(fallback_sp)) {
            static uint8_t px[64 * 64 * 4];
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 64; x++) {
                    int idx = (y * 64 + x) * 4;
                    px[idx + 0] = (uint8_t) (28 + (y * 34) / 64);
                    px[idx + 1] = (uint8_t) (42 + (y * 48) / 64);
                    px[idx + 2] = (uint8_t) (84 + (x * 56) / 64);
                    px[idx + 3] = 255;
                }
            }
            SkinSlotData slot = { px, 64, 64, 64, 1 };
            void *tex = skin_create_tex(base, &slot);
            if (tex) fallback_sp = skin_create_sprite(base, tex, 0.f, 0.f, 64.f, 64.f, 0.5f, 0.5f, 100.f);
        }
        found = fallback_sp;
    }
    return found;
}

static bool ch_apply_custom_image_loader(uintptr_t base, void *ldr, Il2CppStringObj *code, bool isLowRes) {
    if (!ldr || !code) return false;
    char keyBuf[192];
    if (!ch_u16_to_utf8(code, keyBuf, sizeof(keyBuf))) return false;
    const char *pnx = strstr(keyBuf, "PNX_");
    if (!pnx) return false;

    void *sp = ch_get_or_build_cover_sprite(base, pnx);
    if (!sp) return false;

    fn_img_check_init checkInit = (fn_img_check_init) (base + CH_RVA_IMG_CHECK_INIT);
    fn_img_set_file setFile = (fn_img_set_file) (base + CH_RVA_IMG_SET_FILE);
    fn_img_set_enabled setImgEnabled = (fn_img_set_enabled) (base + CH_RVA_IMG_SET_ENABLED);
    checkInit(ldr, NULL);
    ch_set_ref(ldr, (char *) ldr + 0x38, code);
    setFile(ldr, sp, NULL);
    setImgEnabled(ldr, true, NULL);
    /* Direct fallback in case _initialized (+0x30) is neither 1 nor 2 */
    int initMode = *(int32_t *) ((char *) ldr + 0x30);
    if (initMode != 1 && initMode != 2) {
        void *uiImg = *(void **) ((char *) ldr + 0x20);
        void *sr    = *(void **) ((char *) ldr + 0x28);
        if (uiImg && skin_unity_obj_alive(uiImg)) {
            fn_ui_image_set_sprite setImgSp = (fn_ui_image_set_sprite) (base + CH_RVA_UI_IMAGE_SET_SPRITE);
            setImgSp(uiImg, sp, NULL);
        }
        if (sr && skin_unity_obj_alive(sr)) {
            sr_set_sprite_original(sr, sp, NULL);
        }
    }
    *((uint8_t *) ldr + 0x51) = 1; /* ImageLoaded = true */
    if (isLowRes) {
        ch_set_ref(ldr, (char *) ldr + 0x60, code); /* lowResImageCode */
        *((uint8_t *) ldr + 0x78) = 1; /* loadedImage = true */
        *((uint8_t *) ldr + 0x79) = 1; /* loadImageOver = true */
        *((uint8_t *) ldr + 0x7A) = 1; /* loadedLowResImage = true */
    }
    void *onLoaded = *(void **) ((char *) ldr + 0x58);
    if (onLoaded && p_class_get_method_from_name && p_runtime_invoke) {
        void *actCls = *(void **) onLoaded;
        const void *invM = actCls ? p_class_get_method_from_name(actCls, "Invoke", 0) : NULL;
        if (invM) {
            void *exc = NULL;
            p_runtime_invoke(invM, onLoaded, NULL, &exc);
        }
    }
    atomic_fetch_add_explicit(&ch_stat_covers_applied, 1, memory_order_relaxed);
    return true;
}

static void *ch_upload_pcm_to_clip(uintptr_t base, const char *key,
                                   const int16_t *pcm, size_t len, int rate, int ch,
                                   long long *outUploadMs) {
    if (!key || !pcm || len == 0 || ch <= 0) return NULL;
    if (rate <= 0) rate = 44100;
    int lengthFrames = (int) (len / (size_t) ch);
    if (lengthFrames <= 0) return NULL;

    long long u0 = ch_now_ms();
    fn_audioclip_create5 createClip = (fn_audioclip_create5) (base + CH_RVA_AUDIOCLIP_CREATE5);
    fn_audioclip_setdata2 setData = (fn_audioclip_setdata2) (base + CH_RVA_AUDIOCLIP_SETDATA2);
    fn_obj_set_hflags setHFlags = (fn_obj_set_hflags) (base + SKIN_RVA_OBJ_SET_HFLAGS);
    void *clip = createClip(p_string_new(key), lengthFrames, ch, rate, false, NULL);
    if (!clip || !skin_unity_obj_alive(clip)) return NULL;

    const int CHUNK_FRAMES = 65536;
    int firstChunk = lengthFrames < CHUNK_FRAMES ? lengthFrames : CHUNK_FRAMES;
    Il2CppArrayObj *chunkArr = p_array_new(cls_single, (uintptr_t) firstChunk * (uintptr_t) ch);
    if (!chunkArr) return NULL;

    for (int frameOff = 0; frameOff < lengthFrames; ) {
        int takeFrames = lengthFrames - frameOff;
        if (takeFrames > CHUNK_FRAMES) takeFrames = CHUNK_FRAMES;
        Il2CppArrayObj *useArr = (takeFrames == firstChunk)
                ? chunkArr
                : p_array_new(cls_single, (uintptr_t) takeFrames * (uintptr_t) ch);
        if (!useArr) break;
        float *dst = (float *) useArr->vector;
        const int16_t *src = pcm + (size_t) frameOff * (size_t) ch;
        size_t nSamp = (size_t) takeFrames * (size_t) ch;
        for (size_t k = 0; k < nSamp; k++) {
            dst[k] = (float) src[k] * (1.0f / 32768.0f);
        }
        setData(clip, useArr, frameOff, NULL);
        frameOff += takeFrames;
    }

    setHFlags(clip, 61, NULL);
    skin_pin(clip);
    ch_cached_clip = clip;
    strncpy(ch_cached_clip_key, key, sizeof(ch_cached_clip_key) - 1);
    ch_cached_clip_key[sizeof(ch_cached_clip_key) - 1] = '\0';
    if (outUploadMs) *outUploadMs = ch_now_ms() - u0;
    return clip;
}

static void ch_attach_clip_to_source(uintptr_t base, void *src, void *clip) {
    if (!src || !clip || !skin_unity_obj_alive(src) || !skin_unity_obj_alive(clip)) return;
    ch_set_ref(src, (char *) src + 0x28, clip);
    void *asrc = *(void **) ((char *) src + 0x30);
    if (asrc && skin_unity_obj_alive(asrc)) {
        fn_audiosrc_set_clip setClip = (fn_audiosrc_set_clip) (base + CH_RVA_AUDIOSRC_SET_CLIP);
        setClip(asrc, clip, NULL);
    }
    *((uint8_t *) src + 0x3c) = 1; /* loadOver = true */
    atomic_fetch_add_explicit(&ch_stat_audio_applied, 1, memory_order_relaxed);
    if (*((uint8_t *) src + 0x44) || *((uint8_t *) src + 0x45)) {
        fn_audio_source_play playFn = (fn_audio_source_play) (base + CH_RVA_AUDIO_SOURCE_PLAY);
        playFn(src, NULL);
    }
}

static void ch_request_audio_decode_async(const char *key, int gen) {
    if (!key || !g_skin_jvm || !g_chapter_host_cls || !g_decode_audio_mid) return;
    JNIEnv *env = NULL;
    bool attached = false;
    jint st = (*g_skin_jvm)->GetEnv(g_skin_jvm, (void **) &env, JNI_VERSION_1_6);
    if (st == JNI_EDETACHED) {
        if ((*g_skin_jvm)->AttachCurrentThread(g_skin_jvm, &env, NULL) == JNI_OK) attached = true;
    }
    if (!env) return;
    jstring jKey = (*env)->NewStringUTF(env, key);
    if (jKey) {
        (*env)->CallStaticVoidMethod(env, g_chapter_host_cls, g_decode_audio_mid, jKey, (jint) gen);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        (*env)->DeleteLocalRef(env, jKey);
    }
    if (attached) (*g_skin_jvm)->DetachCurrentThread(g_skin_jvm);
}

static void ch_decode_audio_sync_from_java(const char *key, int gen) {
    if (!key || !g_skin_jvm || !g_chapter_host_cls || !g_decode_audio_sync_mid) return;
    JNIEnv *env = NULL;
    bool attached = false;
    jint st = (*g_skin_jvm)->GetEnv(g_skin_jvm, (void **) &env, JNI_VERSION_1_6);
    if (st == JNI_EDETACHED) {
        if ((*g_skin_jvm)->AttachCurrentThread(g_skin_jvm, &env, NULL) == JNI_OK) attached = true;
    }
    if (!env) return;
    jstring jKey = (*env)->NewStringUTF(env, key);
    if (jKey) {
        (void) (*env)->CallStaticBooleanMethod(env, g_chapter_host_cls, g_decode_audio_sync_mid, jKey, (jint) gen);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        (*env)->DeleteLocalRef(env, jKey);
    }
    if (attached) (*g_skin_jvm)->DetachCurrentThread(g_skin_jvm);
}

/* ---- Chapter & Chart Hook Implementations ---- */

/* Must be called from the Unity main thread only. */
static void ch_try_repatch_pending(void) {
    if (!atomic_load_explicit(&ch_repatch_pending, memory_order_acquire)) return;
    if (!il2cpp_base || !ch_ensure_api(il2cpp_base)) return;
    fn_gi_get_main getMain = (fn_gi_get_main) (il2cpp_base + CH_RVA_GAMEINFO_GET_MAIN);
    void *gi = getMain(NULL);
    if (!gi) return;
    ch_patch_game_info(il2cpp_base, gi);
    if (atomic_load_explicit(&ch_repatch_pending, memory_order_acquire)) {
        ch_diag_log("repaint pending: patched GameInformation after late commit");
    }
}

static void ch_gi_awake_hook(void *gi, const void *method) {
    ch_gi_awake_original(gi, method);
    if (gi && il2cpp_base) {
        ch_patch_game_info(il2cpp_base, gi);
    }
}

static void ch_chsel_start_hook(void *cs, const void *method) {
    ch_try_repatch_pending();
    if (cs && il2cpp_base && atomic_load_explicit(&ch_data_rev, memory_order_acquire) > 0) {
        if (!ch_ensure_api(il2cpp_base)) {
            ch_chsel_start_original(cs, method);
            return;
        }
        fn_gi_get_main getMain = (fn_gi_get_main) (il2cpp_base + CH_RVA_GAMEINFO_GET_MAIN);
        void *gi = getMain(NULL);
        if (gi) ch_patch_game_info(il2cpp_base, gi);

        pthread_mutex_lock(&ch_lock);
        bool ok = ch_ensure_api(il2cpp_base) && p_obj_inst2 && sys_type_chinfo;
        void *panelTr = ok ? *(void **) ((char *) cs + 0x38) : NULL;
        if (ok && panelTr && skin_unity_obj_alive(panelTr)) {
            fn_comp_get_tr getGoTr = (fn_comp_get_tr) (il2cpp_base + CH_RVA_GO_GET_TRANSFORM);
            fn_tr_get_childcount getCnt = (fn_tr_get_childcount) (il2cpp_base + CH_RVA_TR_GET_CHILDCOUNT);
            fn_tr_get_child getChild = (fn_tr_get_child) (il2cpp_base + CH_RVA_TR_GET_CHILD);
            fn_comp_get_go getGo = (fn_comp_get_go) (il2cpp_base + SKIN_RVA_COMP_GET_GO);
            fn_go_getcomp_type getComp = (fn_go_getcomp_type) (il2cpp_base + SKIN_RVA_GO_GETCOMP_TYPE);
            fn_tr_set_sibling setSib = (fn_tr_set_sibling) (il2cpp_base + CH_RVA_TR_SET_SIBLING);

            int childCount = getCnt(panelTr, NULL);
            void *templateCardGo = NULL;
            for (int i = 0; i < childCount; i++) {
                void *childTr = getChild(panelTr, i, NULL);
                void *childGo = childTr ? getGo(childTr, NULL) : NULL;
                void *ci = childGo ? getComp(childGo, sys_type_chinfo, NULL) : NULL;
                if (!ci) continue;
                char codeBuf[128];
                if (ch_u16_to_utf8(*(Il2CppStringObj **) ((char *) ci + 0x20), codeBuf, sizeof(codeBuf))) {
                    if (strcmp(codeBuf, "MainStoryLegacy") == 0 || strcmp(codeBuf, "Single") == 0) {
                        templateCardGo = childGo;
                        if (strcmp(codeBuf, "MainStoryLegacy") == 0) break;
                    }
                }
            }

            if (templateCardGo) {
                fn_go_set_active setActive = (fn_go_set_active) (il2cpp_base + CH_RVA_GO_SET_ACTIVE);
                Il2CppArrayObj *giChs = gi ? *(Il2CppArrayObj **) ((char *) gi + 0xe0) : NULL;
                int addedCards = 0;
                for (int i = 0; i < ch_cfg_count; i++) {
                    const ChapterCfgRec *cfg = &ch_cfgs[i];
                    if (cfg->built_in) continue;

                    /* Ensure GameInformation.chapters already has a Chapter for cfg->code so ChapterSelector.Start won't throw */
                    bool hasGiChapter = false;
                    if (giChs && giChs->max_length > 0 && giChs->max_length < 512) {
                        for (uintptr_t gIdx = 0; gIdx < giChs->max_length; gIdx++) {
                            void *gCh = giChs->vector[gIdx];
                            if (!gCh) continue;
                            char gBuf[128];
                            if (ch_u16_to_utf8(*(Il2CppStringObj **) ((char *) gCh + 0x10), gBuf, sizeof(gBuf))
                                && strcmp(gBuf, cfg->code) == 0) {
                                hasGiChapter = true;
                                break;
                            }
                        }
                    }
                    if (!hasGiChapter) continue;

                    /* Deduplicate: skip if a child card with cfg->code already exists */
                    bool alreadyPresent = false;
                    int curCount = getCnt(panelTr, NULL);
                    for (int ciIdx = 0; ciIdx < curCount; ciIdx++) {
                        void *cTr = getChild(panelTr, ciIdx, NULL);
                        void *cGo = cTr ? getGo(cTr, NULL) : NULL;
                        void *ciObj = cGo ? getComp(cGo, sys_type_chinfo, NULL) : NULL;
                        if (!ciObj) continue;
                        char cBuf[128];
                        if (ch_u16_to_utf8(*(Il2CppStringObj **) ((char *) ciObj + 0x20), cBuf, sizeof(cBuf))
                            && strcmp(cBuf, cfg->code) == 0) {
                            alreadyPresent = true;
                            break;
                        }
                    }
                    if (alreadyPresent) continue;

                    void *cloneGo = p_obj_inst2(templateCardGo, panelTr, m_obj_inst2);
                    if (!cloneGo || !skin_unity_obj_alive(cloneGo)) continue;
                    void *ci = getComp(cloneGo, sys_type_chinfo, NULL);
                    if (!ci) continue;
                    ch_set_ref(ci, (char *) ci + 0x20, p_string_new(cfg->code));
                    void *unlocked = ch_make_unlocked_info();
                    if (unlocked) ch_set_ref(ci, (char *) ci + 0x30, unlocked);
                    const char *ck = (cfg->cover_key && cfg->cover_key[0]) ? cfg->cover_key : cfg->code;
                    ch_set_ref(ci, (char *) ci + 0x38, p_string_new(ck));
                    ch_set_ref(ci, (char *) ci + 0x40, p_string_new(ck));
                    setActive(cloneGo, true, NULL);
                    /* Place custom chapters right after AllSong (0) and Single (1) so user sees them immediately */
                    void *cloneTr = getGoTr(cloneGo, NULL);
                    if (cloneTr) setSib(cloneTr, 2 + addedCards, NULL);
                    addedCards++;
                }
                if (addedCards > 0) {
                    atomic_fetch_add_explicit(&ch_stat_cards_cloned, addedCards, memory_order_relaxed);
                    LOG("cloned %d custom ChapterInfo cards into ChapterSelector", addedCards);
                }
            }
        }
        pthread_mutex_unlock(&ch_lock);
    }

    ch_chsel_start_original(cs, method);

    /* Post-Start: log _chapterInfos codes, unlock custom cards, override visible title/subTitle & covers */
    if (cs && il2cpp_base && atomic_load_explicit(&ch_data_rev, memory_order_acquire) > 0 && ch_ensure_api(il2cpp_base)) {
        pthread_mutex_lock(&ch_lock);
        Il2CppArrayObj *infos = *(Il2CppArrayObj **) ((char *) cs + 0x20);
        fn_go_set_active setActive = (fn_go_set_active) (il2cpp_base + CH_RVA_GO_SET_ACTIVE);
        if (infos && infos->max_length > 0 && infos->max_length < 256) {
            char summaryBuf[1024];
            size_t spos = 0;
            summaryBuf[0] = '\0';
            for (uintptr_t i = 0; i < infos->max_length; i++) {
                void *ci = infos->vector[i];
                if (!ci) continue;
                char codeBuf[128];
                if (!ch_u16_to_utf8(*(Il2CppStringObj **) ((char *) ci + 0x20), codeBuf, sizeof(codeBuf))) {
                    snprintf(codeBuf, sizeof(codeBuf), "<null>");
                }
                if (spos + strlen(codeBuf) + 3 < sizeof(summaryBuf)) {
                    if (i > 0) summaryBuf[spos++] = ',';
                    memcpy(summaryBuf + spos, codeBuf, strlen(codeBuf));
                    spos += strlen(codeBuf);
                    summaryBuf[spos] = '\0';
                }
                for (int k = 0; k < ch_cfg_count; k++) {
                    if (strcmp(codeBuf, ch_cfgs[k].code) != 0) continue;
                    void *lockedGo = *(void **) ((char *) ci + 0x68);
                    void *moreGo   = *(void **) ((char *) ci + 0x78);
                    if (lockedGo && skin_unity_obj_alive(lockedGo)) setActive(lockedGo, false, NULL);
                    if (moreGo   && skin_unity_obj_alive(moreGo))   setActive(moreGo, true, NULL);
                    void *bannerObj = *(void **) ((char *) ci + 0x80);
                    void *titleObj  = *(void **) ((char *) ci + 0x88);
                    void *subObj    = *(void **) ((char *) ci + 0x90);
                    if (!ch_cfgs[k].built_in) {
                        const char *bText = (ch_cfgs[k].title && ch_cfgs[k].title[0]) ? ch_cfgs[k].title : ch_cfgs[k].code;
                        ch_set_any_text(il2cpp_base, bannerObj, bText);
                    }
                    if (ch_cfgs[k].title && ch_cfgs[k].title[0]) ch_set_any_text(il2cpp_base, titleObj, ch_cfgs[k].title);
                    if (ch_cfgs[k].subtitle && ch_cfgs[k].subtitle[0]) ch_set_any_text(il2cpp_base, subObj, ch_cfgs[k].subtitle);

                    if (!ch_cfgs[k].built_in) {
                        const char *ck = (ch_cfgs[k].cover_key && ch_cfgs[k].cover_key[0])
                                ? ch_cfgs[k].cover_key : ch_cfgs[k].code;
                        Il2CppStringObj *ckStr = p_string_new(ck);
                        void *coverLdr = *(void **) ((char *) ci + 0x50);
                        void *blurLdr  = *(void **) ((char *) ci + 0x58);
                        if (ckStr && coverLdr && skin_unity_obj_alive(coverLdr)) {
                            ch_apply_custom_image_loader(il2cpp_base, coverLdr, ckStr, true);
                        }
                        if (ckStr && blurLdr && skin_unity_obj_alive(blurLdr)) {
                            ch_apply_custom_image_loader(il2cpp_base, blurLdr, ckStr, false);
                        }
                    }
                    break;
                }
            }
            LOG("ChapterSelector._chapterInfos count=%lu codes=[%s]",
                (unsigned long) infos->max_length, summaryBuf);
        }
        pthread_mutex_unlock(&ch_lock);
    }
}

static void *ch_getlsi_hook(void *si, int diffIdx, const void *method) {
    void *lsi = ch_getlsi_original(si, diffIdx, method);
    if (si && lsi && il2cpp_base && atomic_load_explicit(&ch_data_rev, memory_order_acquire) > 0
        && ch_ensure_api(il2cpp_base)) {
        char sidBuf[160];
        if (ch_u16_to_utf8(*(Il2CppStringObj **) ((char *) si + 0x10), sidBuf, sizeof(sidBuf))
            && strncmp(sidBuf, "PNX_SONG_", 9) == 0) {
            atomic_store_explicit(&ch_active_diff_idx, diffIdx, memory_order_release);
            const char *rawId = sidBuf + 9;
            char musicKey[192], coverKey[192];
            snprintf(musicKey, sizeof(musicKey), "PNX_MUSIC_%s", rawId);
            snprintf(coverKey, sizeof(coverKey), "PNX_COVER_SONG_%s", rawId);
            ch_set_ref(lsi, (char *) lsi + 0x48, p_string_new(musicKey));
            /* Use a tiny real Addressables chart as carrier so Addressables completes cleanly; TextAsset.get_text swaps JSON */
            ch_set_ref(lsi, (char *) lsi + 0x50, p_string_new("Assets/Tracks/Glaciaxion.SunsetRay.0/Chart_IN.json"));
            ch_set_ref(lsi, (char *) lsi + 0x58, p_string_new(coverKey));
            LOG("routed custom LevelStartInfo for %s", sidBuf);
        }
    }
    return lsi;
}

static void ch_img_setcode_hook(void *ldr, Il2CppStringObj *code, const void *method) {
    if (ldr && code && il2cpp_base && ch_ensure_api(il2cpp_base)
        && ch_apply_custom_image_loader(il2cpp_base, ldr, code, false)) {
        return;
    }
    ch_img_setcode_original(ldr, code, method);
}

static void ch_imglow_setcode_hook(void *ldr, Il2CppStringObj *code, const void *method) {
    if (ldr && code && il2cpp_base && ch_ensure_api(il2cpp_base)
        && ch_apply_custom_image_loader(il2cpp_base, ldr, code, true)) {
        return;
    }
    ch_imglow_setcode_original(ldr, code, method);
}

static void ch_imglow_setlowres_hook(void *ldr, Il2CppStringObj *code, const void *method) {
    if (ldr && code && il2cpp_base && ch_ensure_api(il2cpp_base)
        && ch_apply_custom_image_loader(il2cpp_base, ldr, code, true)) {
        return;
    }
    ch_imglow_setlowres_original(ldr, code, method);
}

static void ch_imglow_settrans_hook(void *ldr, Il2CppStringObj *newCode, float transTime, const void *method) {
    if (ldr && newCode && il2cpp_base && ch_ensure_api(il2cpp_base)
        && ch_apply_custom_image_loader(il2cpp_base, ldr, newCode, true)) {
        return;
    }
    ch_imglow_settrans_original(ldr, newCode, transTime, method);
}

static bool ch_img_load_movenext_hook(void *sm, const void *method) {
    if (sm && il2cpp_base && ch_ensure_api(il2cpp_base)) {
        void *ldr = *(void **) ((char *) sm + 0x20);
        Il2CppStringObj *thisCode = *(Il2CppStringObj **) ((char *) sm + 0x28);
        if (ldr && thisCode && ch_apply_custom_image_loader(il2cpp_base, ldr, thisCode, false)) {
            *(int32_t *) ((char *) sm + 0x10) = -1;
            return false;
        }
    }
    return ch_img_load_movenext_original(sm, method);
}

static void ch_audio_setclip_hook(void *src, Il2CppStringObj *key, const void *method) {
    if (src && key && il2cpp_base && ch_ensure_api(il2cpp_base)) {
        char keyBuf[192];
        const char *pnx = ch_u16_to_utf8(key, keyBuf, sizeof(keyBuf)) ? strstr(keyBuf, "PNX_") : NULL;
        if (pnx) {
            char tok[160];
            size_t tlen = 0;
            while (pnx[tlen] && tlen + 1 < sizeof(tok)) {
                unsigned char c = (unsigned char) pnx[tlen];
                if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '-') {
                    tok[tlen++] = (char) c;
                } else {
                    break;
                }
            }
            tok[tlen] = '\0';
            char lookupKey[192];
            bool isPreview = (strncmp(tok, "PNX_SONG_", 9) == 0);
            if (isPreview) {
                snprintf(lookupKey, sizeof(lookupKey), "PNX_MUSIC_%s", tok + 9);
            } else {
                snprintf(lookupKey, sizeof(lookupKey), "%s", tok);
            }
            if (ch_cached_clip && skin_unity_obj_alive(ch_cached_clip)
                && strcmp(ch_cached_clip_key, lookupKey) == 0) {
                ch_set_ref(src, (char *) src + 0x20, key);
                ch_attach_clip_to_source(il2cpp_base, src, ch_cached_clip);
                ch_diag_log("audio clip cache hit: %s (0ms)", lookupKey);
                return;
            }

            /* Pre-decoded PCM from the applied bundle: upload right away, no decoding at all. */
            bool predecodedFound = false;
            {
                long long uploadMs = 0;
                void *clip = NULL;
                /*
                 * Hold ch_lock across the upload: a concurrent chapter re-sync could otherwise
                 * ch_clear_data_locked() this buffer while it is still being read. ch_lock is
                 * recursive and ch_upload_pcm_to_clip never takes it, so this is safe.
                 */
                pthread_mutex_lock(&ch_lock);
                for (int i = 0; i < ch_predecoded_count; i++) {
                    if (strcmp(ch_predecoded[i].key, lookupKey) == 0 && ch_predecoded[i].pcm) {
                        predecodedFound = true;
                        clip = ch_upload_pcm_to_clip(il2cpp_base, lookupKey, ch_predecoded[i].pcm,
                                                     ch_predecoded[i].len, ch_predecoded[i].rate,
                                                     ch_predecoded[i].ch, &uploadMs);
                        break;
                    }
                }
                pthread_mutex_unlock(&ch_lock);
                if (clip) {
                    ch_set_ref(src, (char *) src + 0x20, key);
                    ch_attach_clip_to_source(il2cpp_base, src, clip);
                    ch_diag_log("audio pre-decoded READY key=%s (decode=0ms upload=%lldms)", lookupKey, uploadMs);
                    return;
                }
                if (predecodedFound) {
                    ch_diag_log("audio pre-decoded upload FAILED key=%s; falling back to decode", lookupKey);
                }
            }

            if (isPreview) {
                bool retargeted = false;
                int reqGen = 0;
                pthread_mutex_lock(&ch_pcm_lock);
                if (ch_pending_audio_key[0] && strcmp(ch_pending_audio_key, lookupKey) == 0
                    && atomic_load_explicit(&ch_audio_req_gen, memory_order_relaxed) > 0) {
                    ch_pending_audio_src = src;
                    retargeted = true;
                } else {
                    reqGen = atomic_fetch_add_explicit(&ch_audio_req_gen, 1, memory_order_acq_rel) + 1;
                    atomic_store_explicit(&ch_audio_ready_gen, 0, memory_order_release);
                    ch_stage_clear_locked();
                    ch_pending_audio_src = src;
                    snprintf(ch_pending_audio_key, sizeof(ch_pending_audio_key), "%s", lookupKey);
                }
                pthread_mutex_unlock(&ch_pcm_lock);

                ch_set_ref(src, (char *) src + 0x20, key);
                ch_set_ref(src, (char *) src + 0x28, NULL);
                *((uint8_t *) src + 0x3c) = 0; /* loadOver = false while async preview decoding */
                if (!retargeted) {
                    ch_request_audio_decode_async(lookupKey, reqGen);
                }
                return;
            }

            /* Play Scene (PNX_MUSIC_...): join in-flight preview decode or decode synchronously so AudioClip is 100% ready. */
            int16_t *pcm = NULL;
            size_t len = 0;
            int rate = 44100;
            int ch = 2;
            long long decMs = 0;
            int useGen = 0;
            bool needSync = false;

            pthread_mutex_lock(&ch_pcm_lock);
            int curGen = atomic_load_explicit(&ch_audio_req_gen, memory_order_relaxed);
            int readyGen = atomic_load_explicit(&ch_audio_ready_gen, memory_order_acquire);
            if (ch_pending_audio_key[0] && strcmp(ch_pending_audio_key, lookupKey) == 0 && curGen > 0) {
                useGen = curGen;
                ch_pending_audio_src = NULL;
                if (readyGen == curGen && ch_stage_pcm && ch_stage_len > 0) {
                    pcm = ch_stage_pcm;
                    len = ch_stage_len;
                    rate = ch_stage_rate;
                    ch = ch_stage_ch;
                    decMs = ch_audio_decode_ms;
                    ch_stage_pcm = NULL;
                    ch_stage_len = 0;
                    ch_stage_cap = 0;
                    ch_pending_audio_key[0] = '\0';
                    atomic_store_explicit(&ch_audio_ready_gen, 0, memory_order_release);
                } else {
                    needSync = true;
                }
            } else {
                useGen = atomic_fetch_add_explicit(&ch_audio_req_gen, 1, memory_order_acq_rel) + 1;
                atomic_store_explicit(&ch_audio_ready_gen, 0, memory_order_release);
                ch_stage_clear_locked();
                ch_pending_audio_src = NULL;
                snprintf(ch_pending_audio_key, sizeof(ch_pending_audio_key), "%s", lookupKey);
                needSync = true;
            }
            pthread_mutex_unlock(&ch_pcm_lock);

            if (needSync) {
                ch_decode_audio_sync_from_java(lookupKey, useGen);
                pthread_mutex_lock(&ch_pcm_lock);
                if (atomic_load_explicit(&ch_audio_req_gen, memory_order_relaxed) == useGen) {
                    pcm = ch_stage_pcm;
                    len = ch_stage_len;
                    rate = ch_stage_rate;
                    ch = ch_stage_ch;
                    decMs = ch_audio_decode_ms;
                    ch_stage_pcm = NULL;
                    ch_stage_len = 0;
                    ch_stage_cap = 0;
                }
                ch_pending_audio_src = NULL;
                ch_pending_audio_key[0] = '\0';
                atomic_store_explicit(&ch_audio_ready_gen, 0, memory_order_release);
                pthread_mutex_unlock(&ch_pcm_lock);
            }

            void *clip = NULL;
            long long uploadMs = 0;
            if (pcm && len > 0 && ch > 0) {
                clip = ch_upload_pcm_to_clip(il2cpp_base, lookupKey, pcm, len, rate, ch, &uploadMs);
            }
            free(pcm);

            ch_set_ref(src, (char *) src + 0x20, key);
            if (clip) {
                ch_attach_clip_to_source(il2cpp_base, src, clip);
                ch_diag_log("audio play READY key=%s decode=%lldms upload=%lldms", lookupKey, decMs, uploadMs);
            } else {
                ch_set_ref(src, (char *) src + 0x28, NULL);
                *((uint8_t *) src + 0x3c) = 1;
                ch_diag_log("audio play FAILED key=%s len=%zu", lookupKey, len);
            }
            return;
        }
    }
    if (src) {
        pthread_mutex_lock(&ch_pcm_lock);
        if (ch_pending_audio_src == src) {
            atomic_fetch_add_explicit(&ch_audio_req_gen, 1, memory_order_acq_rel);
            atomic_store_explicit(&ch_audio_ready_gen, 0, memory_order_release);
            ch_pending_audio_src = NULL;
            ch_pending_audio_key[0] = '\0';
            ch_stage_clear_locked();
        }
        pthread_mutex_unlock(&ch_pcm_lock);
    }
    ch_audio_setclip_original(src, key, method);
}

static void ch_audio_update_hook(void *src, const void *method) {
    /* Cheap per-frame pump: completes a chapter injection that raced GameInformation.Awake. */
    ch_try_repatch_pending();
    int readyGen = atomic_load_explicit(&ch_audio_ready_gen, memory_order_acquire);
    if (readyGen != 0 && src && il2cpp_base) {
        int16_t *pcm = NULL;
        size_t len = 0;
        int rate = 44100;
        int ch = 2;
        long long decMs = 0;
        char keyCopy[192] = {0};
        bool matched = false;

        pthread_mutex_lock(&ch_pcm_lock);
        int curGen = atomic_load_explicit(&ch_audio_req_gen, memory_order_relaxed);
        if (ch_pending_audio_src == src && curGen > 0 && (readyGen == curGen || readyGen == -curGen)) {
            matched = true;
            pcm = ch_stage_pcm;
            len = ch_stage_len;
            rate = ch_stage_rate;
            ch = ch_stage_ch;
            decMs = ch_audio_decode_ms;
            snprintf(keyCopy, sizeof(keyCopy), "%s", ch_pending_audio_key);
            ch_stage_pcm = NULL;
            ch_stage_len = 0;
            ch_stage_cap = 0;
            ch_stage_rate = 44100;
            ch_stage_ch = 2;
            ch_pending_audio_src = NULL;
            ch_pending_audio_key[0] = '\0';
            atomic_store_explicit(&ch_audio_ready_gen, 0, memory_order_release);
        }
        pthread_mutex_unlock(&ch_pcm_lock);

        if (matched) {
            if (readyGen > 0 && pcm && len > 0 && ch > 0
                && ch_ensure_api(il2cpp_base) && skin_unity_obj_alive(src)) {
                long long uploadMs = 0;
                void *clip = ch_upload_pcm_to_clip(il2cpp_base, keyCopy, pcm, len, rate, ch, &uploadMs);
                if (clip) {
                    ch_attach_clip_to_source(il2cpp_base, src, clip);
                    ch_diag_log("audio async READY key=%s frames=%d rate=%d ch=%d decode=%lldms upload=%lldms",
                                keyCopy, (int) (len / (size_t) ch), rate, ch, decMs, uploadMs);
                } else {
                    *((uint8_t *) src + 0x3c) = 1;
                    ch_diag_log("audio async CLIP_FAIL key=%s len=%zu", keyCopy, len);
                }
            } else if (skin_unity_obj_alive(src)) {
                *((uint8_t *) src + 0x3c) = 1;
                ch_diag_log("audio async FAILED key=%s readyGen=%d len=%zu", keyCopy, readyGen, len);
            }
            free(pcm);
        }
    }
    ch_audio_update_original(src, method);
}

static Il2CppStringObj *ch_textasset_gettext_hook(void *ta, const void *method) {
    if (ta && il2cpp_base && atomic_load_explicit(&ch_data_rev, memory_order_acquire) > 0
        && ch_ensure_api(il2cpp_base)) {
        fn_gi_get_main getMain = (fn_gi_get_main) (il2cpp_base + CH_RVA_GAMEINFO_GET_MAIN);
        void *gi = getMain(NULL);
        void *lsi = gi ? *(void **) ((char *) gi + 0x30) : NULL;
        Il2CppStringObj *sid = lsi ? *(Il2CppStringObj **) ((char *) lsi + 0x10) : NULL;
        char sidBuf[160];
        if (sid && ch_u16_to_utf8(sid, sidBuf, sizeof(sidBuf)) && strncmp(sidBuf, "PNX_SONG_", 9) == 0) {
            fn_obj_get_name getName = (fn_obj_get_name) (il2cpp_base + SKIN_RVA_OBJ_GET_NAME);
            Il2CppStringObj *tn = getName(ta, NULL);
            if (u16_starts_with_ascii(tn, "Chart_")) {
                Il2CppStringObj *lvlObj = *(Il2CppStringObj **) ((char *) lsi + 0x38);
                char lvlBuf[32] = {0};
                if (lvlObj) ch_u16_to_utf8(lvlObj, lvlBuf, sizeof(lvlBuf));
                char pathBuf[512] = {0};
                char matchedLabel[16] = {0};

                pthread_mutex_lock(&ch_lock);
                for (int i = 0; i < ch_song_count; i++) {
                    if (strcmp(ch_songs[i].songs_id, sidBuf) != 0) continue;
                    int cnt = ch_songs[i].diff_count;
                    if (cnt < 1) break;
                    if (cnt > MAX_SONG_DIFFS) cnt = MAX_SONG_DIFFS;
                    int chosen = -1;
                    if (lvlBuf[0]) {
                        for (int d = 0; d < cnt; d++) {
                            if (ch_songs[i].diff_labels[d] && strcasecmp(ch_songs[i].diff_labels[d], lvlBuf) == 0) {
                                chosen = d;
                                break;
                            }
                        }
                    }
                    if (chosen < 0 && !lvlBuf[0]) {
                        int idx = atomic_load_explicit(&ch_active_diff_idx, memory_order_acquire);
                        if (idx >= 0 && idx < cnt) chosen = idx;
                    }
                    if (chosen < 0) {
                        chosen = 0;
                    }
                    if (ch_songs[i].diff_chart_paths[chosen] && ch_songs[i].diff_chart_paths[chosen][0]) {
                        snprintf(pathBuf, sizeof(pathBuf), "%s", ch_songs[i].diff_chart_paths[chosen]);
                        if (ch_songs[i].diff_labels[chosen]) {
                            snprintf(matchedLabel, sizeof(matchedLabel), "%s", ch_songs[i].diff_labels[chosen]);
                        }
                    }
                    break;
                }
                pthread_mutex_unlock(&ch_lock);

                if (pathBuf[0]) {
                    long long t0 = ch_now_ms();
                    FILE *fp = fopen(pathBuf, "rb");
                    if (fp) {
                        fseek(fp, 0, SEEK_END);
                        long fsz = ftell(fp);
                        fseek(fp, 0, SEEK_SET);
                        if (fsz > 0 && fsz < 128L * 1024L * 1024L) {
                            char *jsonBuf = (char *) malloc((size_t) fsz + 1);
                            if (jsonBuf) {
                                size_t nread = fread(jsonBuf, 1, (size_t) fsz, fp);
                                fclose(fp);
                                jsonBuf[nread] = '\0';
                                Il2CppStringObj *customJson = p_string_new(jsonBuf);
                                free(jsonBuf);
                                if (customJson) {
                                    long long t1 = ch_now_ms();
                                    atomic_fetch_add_explicit(&ch_stat_charts_swapped, 1, memory_order_relaxed);
                                    ch_diag_log("injected custom chart [%s] for %s (%zu bytes, %lldms)",
                                                matchedLabel, sidBuf, nread, t1 - t0);
                                    return customJson;
                                } else {
                                    ch_diag_log("chart p_string_new FAILED for %s (%zu bytes)", sidBuf, nread);
                                }
                            } else {
                                fclose(fp);
                                ch_diag_log("chart malloc FAILED for %s (%ld bytes)", sidBuf, fsz);
                            }
                        } else {
                            fclose(fp);
                            ch_diag_log("chart size invalid for %s (%ld bytes)", sidBuf, fsz);
                        }
                    } else {
                        ch_diag_log("chart fopen FAILED path=%s", pathBuf);
                    }
                } else {
                    ch_diag_log("chart path EMPTY for %s lvl=%s", sidBuf, lvlBuf);
                }
            }
        }
    }
    return ch_textasset_gettext_original(ta, method);
}

#endif
