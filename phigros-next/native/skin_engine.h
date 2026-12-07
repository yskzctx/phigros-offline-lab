#ifndef PHIGROS_NEXT_SKIN_ENGINE_H
#define PHIGROS_NEXT_SKIN_ENGINE_H

#include <jni.h>
#include <dlfcn.h>
#include <elf.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

/* Verified Phigros 4.1.0 (161) RVAs for in-game custom Phira note skin replacement. */
#define SKIN_RVA_SE_PLAYHIT       0x1cc8398UL
#define SKIN_RVA_SE_PLAYUNITYFX   0x1cc8770UL
#define SKIN_RVA_DT_UPDATE        0x1d7323cUL
#define SKIN_RVA_JLC_START        0x1d780b4UL
#define SKIN_RVA_SR_SET_SPRITE    0x3c6ee64UL
#define SKIN_RVA_SR_GET_SPRITE    0x3c6ee28UL
#define SKIN_RVA_SR_SET_COLOR     0x3c6f1e8UL
#define SKIN_RVA_SR_SET_COLOR_INJ 0x3c6f23cUL
#define SKIN_RVA_OBJ_GET_NAME     0x3c648bcUL
#define SKIN_RVA_OBJ_DDOL         0x3c656c4UL
#define SKIN_RVA_OBJ_SET_HFLAGS   0x3c6573cUL
#define SKIN_RVA_COMP_GET_GO      0x3c5d8b4UL
#define SKIN_RVA_GO_GETCOMP_TYPE  0x3c5d968UL
#define SKIN_RVA_BEH_SET_ENABLED  0x3c5cdf8UL
#define SKIN_RVA_TEX_LOADRAW2     0x3c4889cUL
#define SKIN_RVA_TEX_APPLY2       0x3c48b10UL
#define SKIN_RVA_SPRITE_CREATE    0x3c6fc8cUL
#define SKIN_RVA_GO_GETCOMPS_CH2  0x3c5ffd8UL
#define SKIN_RVA_NA_LOAD_CLIP     0x1dc76e8UL
#define SKIN_RVA_NA_UNLOAD        0x1dc90a8UL
#define SKIN_RVA_AUDIOCLIP_CREATE 0x3c17830UL
#define SKIN_RVA_AUDIOCLIP_SETDAT 0x3c175fcUL
#define SKIN_RVA_AUDIOSRC_SETCLIP 0x3c186fcUL

/* JudgeLineControl field offsets in Phigros 4.1.0 (161). */
#define JLC_OFF_CLICK_GO   0x20
#define JLC_OFF_DRAG_GO    0x28
#define JLC_OFF_HOLD_GO    0x30
#define JLC_OFF_FLICK_GO   0x38
#define JLC_OFF_CLICK_HL   0x40
#define JLC_OFF_HOLD_HL0   0x48
#define JLC_OFF_HOLD_HL1   0x50
#define JLC_OFF_DRAG_HL    0x58
#define JLC_OFF_FLICK_HL   0x60

static const unsigned char se_playhit_prefix[16] = {
    0xff,0x03,0x01,0xd1,0xfe,0x5f,0x01,0xa9,0xf6,0x57,0x02,0xa9,0xf4,0x4f,0x03,0xa9};
static const unsigned char se_playunityfx_prefix[16] = {
    0xfe,0x57,0xbe,0xa9,0xf4,0x4f,0x01,0xa9,0x74,0x3d,0x01,0xb0,0x88,0x32,0x5a,0x39};
static const unsigned char dt_update_prefix[16] = {
    0xe8,0x0f,0x1e,0xfc,0xfe,0x07,0x00,0xf9,0xf4,0x4f,0x01,0xa9,0x14,0x38,0x01,0xd0};
static const unsigned char jlc_start_prefix[16] = {
    0xe8,0x0f,0x1e,0xfc,0xfe,0x07,0x00,0xf9,0xf4,0x4f,0x01,0xa9,0xf4,0x37,0x01,0xb0};
static const unsigned char sr_set_sprite_prefix[16] = {
    0xfe,0x57,0xbe,0xa9,0xf4,0x4f,0x01,0xa9,0xb5,0x40,0x00,0xb0,0xa2,0x7e,0x43,0xf9};
static const unsigned char sr_set_color_prefix[16] = {
    0xff,0xc3,0x00,0xd1,0xfe,0x0b,0x00,0xf9,0xf4,0x4f,0x02,0xa9,0xb4,0x40,0x00,0x90};
static const unsigned char sr_set_color_inj_prefix[16] = {
    0xfe,0x57,0xbe,0xa9,0xf4,0x4f,0x01,0xa9,0xb5,0x40,0x00,0x90,0xa2,0xce,0x43,0xf9};

#define SKIN_SLOT_CLICK     0
#define SKIN_SLOT_CLICK_MH  1
#define SKIN_SLOT_DRAG      2
#define SKIN_SLOT_DRAG_MH   3
#define SKIN_SLOT_FLICK     4
#define SKIN_SLOT_FLICK_MH  5
#define SKIN_SLOT_HOLD      6
#define SKIN_SLOT_HOLD_MH   7
#define SKIN_SLOT_HIT_FX    8
#define SKIN_SLOT_COUNT     9

/* Built Unity Sprite table indices. */
#define SP_CLICK        0
#define SP_CLICK_MH     1
#define SP_DRAG         2
#define SP_DRAG_MH      3
#define SP_FLICK        4
#define SP_FLICK_MH     5
#define SP_HOLD_HEAD    6
#define SP_HOLD_BODY    7
#define SP_HOLD_END     8
#define SP_HOLD_MH_HEAD 9
#define SP_HOLD_MH_BODY 10
#define SP_NOTE_COUNT   11
#define MAX_HITFX_FRAMES 256

typedef struct { float x, y, w, h; } URect;
typedef struct { float x, y; } UVec2;
typedef struct { float x, y, z, w; } UVec4;

typedef struct {
    void *methodPointer;
    void *invoker_method;
    const char *name;
} Il2CppMethodInfoHead;

typedef struct {
    void *klass;
    void *monitor;
    int32_t length;
    uint16_t chars[1];
} Il2CppStringObj;

typedef struct {
    void *klass;
    void *monitor;
    void *bounds;
    uintptr_t max_length;
    void *vector[1];
} Il2CppArrayObj;

typedef struct {
    uint8_t *rgba;
    int w;
    int h;
    int raw_w;
    int sample_size;
} SkinSlotData;

typedef Il2CppStringObj *(*fn_skin_string_new)(const char *str);
typedef Il2CppArrayObj *(*fn_skin_array_new)(void *elemClass, uintptr_t length);
typedef void *(*fn_skin_audioclip_create5)(Il2CppStringObj *name, int lenSamples, int ch, int freq, bool stream, const void *method);
typedef bool (*fn_skin_audioclip_setdata2)(void *clip, Il2CppArrayObj *data, int offset, const void *method);
typedef void (*fn_skin_audiosrc_setclip)(void *asrc, void *clip, const void *method);
typedef void *(*fn_na_load_clip)(void *audioClip, const void *method);
typedef void (*fn_na_unload)(void *naPtr, const void *method);

typedef struct {
    float *pcm;
    int total_samples;
    int rate;
    int ch;
} SkinAudioPcm;
typedef void *(*fn_domain_get)(void);
typedef void **(*fn_domain_get_assemblies)(void *domain, size_t *size);
typedef void *(*fn_assembly_get_image)(void *assembly);
typedef void *(*fn_class_from_name)(void *image, const char *ns, const char *name);
typedef void *(*fn_object_new)(void *klass);
typedef uint32_t (*fn_gchandle_new)(void *obj, bool pinned);
typedef void (*fn_gchandle_free)(uint32_t handle);
typedef void *(*fn_class_get_type)(void *klass);
typedef void *(*fn_type_get_object)(void *type);
typedef const void *(*fn_class_get_methods)(void *klass, void **iter);
typedef const char *(*fn_method_get_name)(const void *method);
typedef uint32_t (*fn_method_get_param_count)(const void *method);
typedef const void *(*fn_method_get_param)(const void *method, uint32_t index);
typedef char *(*fn_type_get_name)(const void *type);
typedef void (*fn_il2cpp_free)(void *ptr);
typedef void *(*fn_skin_class_get_field)(void *klass, const char *name);
typedef void (*fn_skin_field_static_val)(void *field, void *value);

/* UnityEngine method pointers */
typedef void (*fn_se_playhit)(void *se, int idx, const void *method);
typedef void (*fn_dt_update)(void *dt, const void *method);
typedef void (*fn_jlc_start)(void *jlc, const void *method);
typedef void (*fn_sr_set_sprite)(void *sr, void *sp, const void *method);
typedef void *(*fn_sr_get_sprite)(void *sr, const void *method);
typedef void (*fn_sr_set_color)(void *sr, UVec4 col, const void *method);
typedef void (*fn_sr_set_color_inj)(void *sr, const UVec4 *col, const void *method);
typedef Il2CppStringObj *(*fn_obj_get_name)(void *obj, const void *method);
typedef void (*fn_obj_ddol)(void *obj, const void *method);
typedef void (*fn_obj_set_hflags)(void *obj, int flags, const void *method);
typedef void *(*fn_comp_get_go)(void *comp, const void *method);
typedef void *(*fn_go_getcomp_type)(void *go, void *sysType, const void *method);
typedef void (*fn_beh_set_enabled)(void *beh, bool enabled, const void *method);
typedef void (*fn_tex_ctor4)(void *tex, int w, int h, int fmt, bool mipChain, const void *method);
typedef void (*fn_tex_loadraw2)(void *tex, void *data, int size, const void *method);
typedef void (*fn_tex_apply2)(void *tex, bool updateMips, bool makeNoLongerReadable, const void *method);
typedef void *(*fn_sprite_create_inj)(void *tex, const URect *rect, const UVec2 *pivot,
                                      float ppu, uint32_t extrude, int meshType,
                                      const UVec4 *border, bool genFallback,
                                      void *secTex, const void *method);
typedef Il2CppArrayObj *(*fn_go_getcomps_ch2)(void *go, void *sysType, bool includeInactive, const void *method);

static fn_se_playhit       se_playhit_original;
static fn_se_playhit       se_playunityfx_original;
static fn_dt_update        dt_update_original;
static fn_jlc_start        jlc_start_original;
static fn_sr_set_sprite    sr_set_sprite_original;
static fn_sr_set_color     sr_set_color_original;
static fn_sr_set_color_inj sr_set_color_inj_original;

static JavaVM *g_skin_jvm = NULL;
static jclass g_skin_host_cls = NULL;
static jmethodID g_play_hit_mid = NULL;

static pthread_mutex_t skin_lock = PTHREAD_MUTEX_INITIALIZER;
static atomic_bool skin_audio_active;
static atomic_bool skin_visual_active;
static atomic_int  skin_pending_gen;
static int         skin_built_gen = 0;

static SkinAudioPcm skin_audio_pcm[3];
static atomic_int   skin_audio_gen;
static int          skin_audio_built_gen = -1;
static bool         skin_na_applied = false;
static bool         skin_unity_audio_applied = false;
static void        *orig_na_ptrs[3];
static bool         has_orig_na_ptrs = false;
static void        *orig_unity_clips[3];
static bool         has_orig_unity_clips = false;
static void        *custom_na_ptrs[3];
static void        *custom_unity_clips[3];
static uint32_t     skin_audio_handles[16];
static int          skin_audio_handle_count = 0;

static SkinSlotData skin_slots[SKIN_SLOT_COUNT];
static int skin_fx_cols = 5;
static int skin_fx_rows = 6;
static int skin_hold_tail = 50;
static int skin_hold_head = 50;
static int skin_hold_tail_mh = 50;
static int skin_hold_head_mh = 50;
static float skin_hitfx_scale = 1.0f;
static int skin_perf_color = (int) 0xFFFFE484u;
static int skin_good_color = (int) 0xFFB4E1FFu;

/* Unity objects pinned via il2cpp_gchandle_new (built on Unity Main Thread) */
static void *built_note_sprites[SP_NOTE_COUNT];
static void *built_hitfx_sprites[MAX_HITFX_FRAMES];
static int   built_hitfx_count = 0;
static uint32_t pinned_handles[512];
static int pinned_count = 0;
static bool in_skin_apply = false;

/* Fast O(1) direct-mapped hash cache for SpriteRenderer.set_sprite & DestroyThis.Update */
#define CACHE_MAP_MASK 511
typedef struct {
    void *orig_sp;
    int kind;   /* >=0 note sprite index, -100..-129 hitfx frame 0..29, -200 judgeline, -1 ignore */
} SpritePtrCacheEntry;
static SpritePtrCacheEntry sp_cache[CACHE_MAP_MASK + 1];

static void *last_perf_prefab_go = NULL;
static void *last_good_prefab_go = NULL;
static int   last_perf_prefab_gen = 0;
static int   last_good_prefab_gen = 0;

typedef struct {
    void *dt;
    void *native_ptr;
    void *sr;
    uint8_t kind; /* 0=unset, 1=perf, 2=good, 3=ignore */
    int last_frame;
} HitFxCacheEntry;
static HitFxCacheEntry hitfx_cache[64];

/* Resolved il2cpp runtime pointers */
static bool il2cpp_api_tried = false;
static bool il2cpp_api_ok = false;
static fn_domain_get            p_domain_get;
static fn_domain_get_assemblies p_domain_get_assemblies;
static fn_assembly_get_image    p_assembly_get_image;
static fn_class_from_name       p_class_from_name;
static fn_object_new            p_object_new;
static fn_gchandle_new          p_gchandle_new;
static fn_gchandle_free         p_gchandle_free;
static fn_class_get_type        p_class_get_type;
static fn_type_get_object       p_type_get_object;
static fn_class_get_methods     p_class_get_methods;
static fn_method_get_name       p_method_get_name;
static fn_method_get_param_count p_method_get_param_count;
static fn_method_get_param      p_method_get_param;
static fn_type_get_name         p_type_get_name;
static fn_il2cpp_free           p_il2cpp_free;
static fn_skin_string_new       skin_p_string_new = NULL;
static fn_skin_array_new        skin_p_array_new = NULL;
static fn_skin_class_get_field  skin_p_class_get_field = NULL;
static fn_skin_field_static_val skin_p_field_static_val = NULL;

static void *cls_tex2d = NULL;
static void *cls_skin_single = NULL;
static void *cls_seplayer = NULL;
static void *sys_type_sr = NULL;
static void *sys_type_anim = NULL;
static fn_tex_ctor4 p_tex_ctor4 = NULL;
static const void *m_tex_ctor4 = NULL;

static void skin_reset_cache(void) {
    memset(sp_cache, 0, sizeof(sp_cache));
    memset(hitfx_cache, 0, sizeof(hitfx_cache));
}

static void skin_release_unity_handles(void) {
    if (p_gchandle_free) {
        for (int i = 0; i < pinned_count; i++) {
            if (pinned_handles[i]) p_gchandle_free(pinned_handles[i]);
        }
    }
    pinned_count = 0;
    memset(built_note_sprites, 0, sizeof(built_note_sprites));
    memset(built_hitfx_sprites, 0, sizeof(built_hitfx_sprites));
    built_hitfx_count = 0;
    skin_reset_cache();
}

static void skin_pin(void *obj) {
    if (!obj || !p_gchandle_new) return;
    if (pinned_count < (int) (sizeof(pinned_handles) / sizeof(pinned_handles[0]))) {
        pinned_handles[pinned_count++] = p_gchandle_new(obj, false);
    }
}

static void *skin_find_class(const char *ns, const char *name) {
    void *dom = p_domain_get();
    if (!dom) return NULL;
    size_t count = 0;
    void **asms = p_domain_get_assemblies(dom, &count);
    if (!asms) return NULL;
    for (size_t i = 0; i < count; i++) {
        void *img = p_assembly_get_image(asms[i]);
        if (!img) continue;
        void *c = p_class_from_name(img, ns, name);
        if (c) return c;
    }
    return NULL;
}

/* Resolve exported symbol directly from libil2cpp.so's in-memory ELF64 PT_DYNAMIC table.
 * Completely bypasses Android 11-16 linker namespace isolation where dlopen("libil2cpp.so", RTLD_NOLOAD) fails. */
static void *skin_elf_find_sym(uintptr_t base, const char *name) {
    if (!base || !name) return NULL;
    const Elf64_Ehdr *eh = (const Elf64_Ehdr *) base;
    if (eh->e_ident[EI_MAG0] != ELFMAG0 || eh->e_ident[EI_MAG1] != ELFMAG1
        || eh->e_ident[EI_MAG2] != ELFMAG2 || eh->e_ident[EI_MAG3] != ELFMAG3
        || eh->e_ident[EI_CLASS] != ELFCLASS64) {
        return NULL;
    }
    const Elf64_Phdr *ph = (const Elf64_Phdr *) (base + eh->e_phoff);
    const Elf64_Dyn *dyn = NULL;
    for (uint16_t i = 0; i < eh->e_phnum; i++) {
        if (ph[i].p_type == PT_DYNAMIC) {
            dyn = (const Elf64_Dyn *) (base + ph[i].p_vaddr);
            break;
        }
    }
    if (!dyn) return NULL;

    uintptr_t symtab_val = 0, strtab_val = 0, hash_val = 0;
    for (int i = 0; i < 256 && dyn[i].d_tag != DT_NULL; i++) {
        if (dyn[i].d_tag == DT_SYMTAB) symtab_val = (uintptr_t) dyn[i].d_un.d_ptr;
        else if (dyn[i].d_tag == DT_STRTAB) strtab_val = (uintptr_t) dyn[i].d_un.d_ptr;
        else if (dyn[i].d_tag == DT_HASH) hash_val = (uintptr_t) dyn[i].d_un.d_ptr;
    }
    if (!symtab_val || !strtab_val || !hash_val) return NULL;

    const Elf64_Sym *symtab = (const Elf64_Sym *) (symtab_val >= base ? symtab_val : base + symtab_val);
    const char *strtab = (const char *) (strtab_val >= base ? strtab_val : base + strtab_val);
    const uint32_t *hash = (const uint32_t *) (hash_val >= base ? hash_val : base + hash_val);

    uint32_t nbucket = hash[0];
    uint32_t nchain = hash[1];
    if (nbucket == 0 || nchain == 0 || nchain > 1000000u) return NULL;
    const uint32_t *buckets = hash + 2;
    const uint32_t *chains = buckets + nbucket;

    uint32_t h = 0;
    for (const unsigned char *p = (const unsigned char *) name; *p; p++) {
        h = (h << 4) + *p;
        uint32_t g = h & 0xf0000000u;
        if (g) h ^= g >> 24;
        h &= ~g;
    }
    uint32_t idx = buckets[h % nbucket];
    uint32_t guard = 0;
    while (idx != 0 && idx < nchain && guard++ < nchain) {
        const Elf64_Sym *s = &symtab[idx];
        if (s->st_value != 0 && strcmp(strtab + s->st_name, name) == 0) {
            return (void *) (base + s->st_value);
        }
        idx = chains[idx];
    }
    return NULL;
}

static void *skin_resolve_il2cpp_sym(uintptr_t base, void *dlh, const char *name) {
    void *p = skin_elf_find_sym(base, name);
    if (!p && dlh) p = dlsym(dlh, name);
    return p;
}

static bool skin_ensure_il2cpp_api(uintptr_t base) {
    if (il2cpp_api_tried) return il2cpp_api_ok;
    il2cpp_api_tried = true;
    void *h = dlopen("libil2cpp.so", RTLD_NOW | RTLD_NOLOAD);
    p_domain_get             = (fn_domain_get) skin_resolve_il2cpp_sym(base, h, "il2cpp_domain_get");
    p_domain_get_assemblies  = (fn_domain_get_assemblies) skin_resolve_il2cpp_sym(base, h, "il2cpp_domain_get_assemblies");
    p_assembly_get_image     = (fn_assembly_get_image) skin_resolve_il2cpp_sym(base, h, "il2cpp_assembly_get_image");
    p_class_from_name        = (fn_class_from_name) skin_resolve_il2cpp_sym(base, h, "il2cpp_class_from_name");
    p_object_new             = (fn_object_new) skin_resolve_il2cpp_sym(base, h, "il2cpp_object_new");
    p_gchandle_new           = (fn_gchandle_new) skin_resolve_il2cpp_sym(base, h, "il2cpp_gchandle_new");
    p_gchandle_free          = (fn_gchandle_free) skin_resolve_il2cpp_sym(base, h, "il2cpp_gchandle_free");
    p_class_get_type         = (fn_class_get_type) skin_resolve_il2cpp_sym(base, h, "il2cpp_class_get_type");
    p_type_get_object        = (fn_type_get_object) skin_resolve_il2cpp_sym(base, h, "il2cpp_type_get_object");
    p_class_get_methods      = (fn_class_get_methods) skin_resolve_il2cpp_sym(base, h, "il2cpp_class_get_methods");
    p_method_get_name        = (fn_method_get_name) skin_resolve_il2cpp_sym(base, h, "il2cpp_method_get_name");
    p_method_get_param_count = (fn_method_get_param_count) skin_resolve_il2cpp_sym(base, h, "il2cpp_method_get_param_count");
    p_method_get_param       = (fn_method_get_param) skin_resolve_il2cpp_sym(base, h, "il2cpp_method_get_param");
    p_type_get_name          = (fn_type_get_name) skin_resolve_il2cpp_sym(base, h, "il2cpp_type_get_name");
    p_il2cpp_free            = (fn_il2cpp_free) skin_resolve_il2cpp_sym(base, h, "il2cpp_free");
    skin_p_string_new        = (fn_skin_string_new) skin_resolve_il2cpp_sym(base, h, "il2cpp_string_new");
    skin_p_array_new         = (fn_skin_array_new) skin_resolve_il2cpp_sym(base, h, "il2cpp_array_new");
    skin_p_class_get_field   = (fn_skin_class_get_field) skin_resolve_il2cpp_sym(base, h, "il2cpp_class_get_field_from_name");
    skin_p_field_static_val  = (fn_skin_field_static_val) skin_resolve_il2cpp_sym(base, h, "il2cpp_field_static_get_value");
    if (h) dlclose(h);

    if (!p_domain_get || !p_domain_get_assemblies || !p_assembly_get_image || !p_class_from_name
        || !p_object_new || !p_gchandle_new || !p_gchandle_free || !p_class_get_type || !p_type_get_object
        || !p_class_get_methods || !p_method_get_name || !p_method_get_param_count || !p_method_get_param
        || !p_type_get_name) {
        LOGE("skin il2cpp API resolve incomplete (base=%lx dlh=%p dom=%p)", (unsigned long) base, h, (void *) p_domain_get);
        return false;
    }

    cls_tex2d = skin_find_class("UnityEngine", "Texture2D");
    cls_skin_single = skin_find_class("System", "Single");
    cls_seplayer = skin_find_class("", "SEPlayer");
    void *cls_sr = skin_find_class("UnityEngine", "SpriteRenderer");
    void *cls_anim = skin_find_class("UnityEngine", "Animator");
    if (!cls_tex2d || !cls_sr) {
        LOGE("skin UnityEngine classes not found");
        return false;
    }
    void *sr_type = p_class_get_type(cls_sr);
    if (sr_type) sys_type_sr = p_type_get_object(sr_type);
    if (cls_anim) {
        void *anim_type = p_class_get_type(cls_anim);
        if (anim_type) sys_type_anim = p_type_get_object(anim_type);
    }

    /* Find exact Texture2D..ctor(Int32, Int32, TextureFormat, Boolean) via metadata */
    void *iter = NULL;
    const void *m;
    while ((m = p_class_get_methods(cls_tex2d, &iter)) != NULL) {
        const char *mname = p_method_get_name(m);
        if (!mname || strcmp(mname, ".ctor") != 0) continue;
        if (p_method_get_param_count(m) != 4) continue;
        char *t2 = p_type_get_name(p_method_get_param(m, 2));
        char *t3 = p_type_get_name(p_method_get_param(m, 3));
        bool match = (t2 && strstr(t2, "TextureFormat") && t3 && strstr(t3, "Boolean"));
        if (p_il2cpp_free) {
            if (t2) p_il2cpp_free(t2);
            if (t3) p_il2cpp_free(t3);
        }
        if (match) {
            p_tex_ctor4 = (fn_tex_ctor4) ((const Il2CppMethodInfoHead *) m)->methodPointer;
            m_tex_ctor4 = m;
            break;
        }
    }
    if (!p_tex_ctor4 || !sys_type_sr) {
        LOGE("skin Texture2D.ctor4 or SpriteRenderer Type missing");
        return false;
    }
    il2cpp_api_ok = true;
    LOG("skin il2cpp API ready tex2d=%p ctor4=%p", cls_tex2d, (void *) p_tex_ctor4);
    return true;
}

static bool skin_unity_obj_alive(void *obj) {
    if (!obj) return false;
    return *(void **) ((char *) obj + 0x10) != NULL;
}

static void *skin_create_tex(uintptr_t base, const SkinSlotData *slot) {
    if (!slot || !slot->rgba || slot->w <= 0 || slot->h <= 0) return NULL;
    void *tex = p_object_new(cls_tex2d);
    if (!tex) return NULL;
    p_tex_ctor4(tex, slot->w, slot->h, 4 /* TextureFormat.RGBA32 */, false /* mipChain */, m_tex_ctor4);
    if (!skin_unity_obj_alive(tex)) {
        LOGE("skin_create_tex: native m_CachedPtr is NULL after ctor4 (%dx%d)", slot->w, slot->h);
        return NULL;
    }
    fn_tex_loadraw2 loadRaw = (fn_tex_loadraw2) (base + SKIN_RVA_TEX_LOADRAW2);
    fn_tex_apply2 apply = (fn_tex_apply2) (base + SKIN_RVA_TEX_APPLY2);
    fn_obj_set_hflags setHFlags = (fn_obj_set_hflags) (base + SKIN_RVA_OBJ_SET_HFLAGS);
    loadRaw(tex, slot->rgba, slot->w * slot->h * 4, NULL);
    apply(tex, false, false, NULL);
    /* HideFlags.HideAndDontSave (61) includes DontUnloadUnusedAsset (32) so scene transitions never destroy it! */
    setHFlags(tex, 61, NULL);
    skin_pin(tex);
    return tex;
}

static void *skin_create_sprite(uintptr_t base, void *tex, float rx, float ry, float rw, float rh,
                                float px, float py, float ppu) {
    if (!tex || rw <= 0.5f || rh <= 0.5f || ppu <= 0.01f) return NULL;
    fn_sprite_create_inj createSp = (fn_sprite_create_inj) (base + SKIN_RVA_SPRITE_CREATE);
    fn_obj_set_hflags setHFlags = (fn_obj_set_hflags) (base + SKIN_RVA_OBJ_SET_HFLAGS);
    URect rect = { rx, ry, rw, rh };
    UVec2 pivot = { px, py };
    UVec4 border = { 0.f, 0.f, 0.f, 0.f };
    /* SpriteMeshType.FullRect = 0 (NOT 1 = Tight, which crops transparent margins and shifts note alignment!) */
    void *sp = createSp(tex, &rect, &pivot, ppu, 0u, 0 /* FullRect */, &border, false, NULL, NULL);
    if (sp && skin_unity_obj_alive(sp)) {
        setHFlags(sp, 61, NULL);
        skin_pin(sp);
        return sp;
    }
    LOGE("skin_create_sprite failed sp=%p rect=(%.1f,%.1f,%.1f,%.1f) ppu=%.2f", sp, rx, ry, rw, rh, ppu);
    return NULL;
}

/* Compute exact Unity PPU so note world width matches official Phigros 9.89 units * (rawW / clickRawW). */
static float skin_ppu_for_slot(const SkinSlotData *slot, float click_raw_w) {
    float target_world_w = 9.89f * ((float) slot->raw_w / click_raw_w);
    if (target_world_w < 1.0f) target_world_w = 9.89f;
    return (float) slot->w / target_world_w;
}

/* Must ONLY be called on Unity Main Thread. */
static void skin_ensure_built_on_main_thread(uintptr_t base) {
    int want_gen = atomic_load_explicit(&skin_pending_gen, memory_order_acquire);
    bool sprites_alive = !atomic_load_explicit(&skin_visual_active, memory_order_acquire)
            || (built_note_sprites[SP_CLICK] && skin_unity_obj_alive(built_note_sprites[SP_CLICK]));
    if (want_gen == skin_built_gen && sprites_alive) return;

    pthread_mutex_lock(&skin_lock);
    want_gen = atomic_load_explicit(&skin_pending_gen, memory_order_acquire);
    sprites_alive = !atomic_load_explicit(&skin_visual_active, memory_order_acquire)
            || (built_note_sprites[SP_CLICK] && skin_unity_obj_alive(built_note_sprites[SP_CLICK]));
    if (want_gen == skin_built_gen && sprites_alive) {
        pthread_mutex_unlock(&skin_lock);
        return;
    }

    skin_release_unity_handles();
    if (!atomic_load_explicit(&skin_visual_active, memory_order_acquire)) {
        skin_built_gen = want_gen;
        pthread_mutex_unlock(&skin_lock);
        return;
    }
    if (!skin_ensure_il2cpp_api(base)) {
        pthread_mutex_unlock(&skin_lock);
        return;
    }

    float click_raw_w = skin_slots[SKIN_SLOT_CLICK].raw_w > 0
            ? (float) skin_slots[SKIN_SLOT_CLICK].raw_w : 989.f;

    /* 1. Single-sprite notes: Click, ClickHL, Drag, DragHL, Flick, FlickHL */
    const int simple_map[6][2] = {
        { SKIN_SLOT_CLICK,    SP_CLICK },
        { SKIN_SLOT_CLICK_MH, SP_CLICK_MH },
        { SKIN_SLOT_DRAG,     SP_DRAG },
        { SKIN_SLOT_DRAG_MH,  SP_DRAG_MH },
        { SKIN_SLOT_FLICK,    SP_FLICK },
        { SKIN_SLOT_FLICK_MH, SP_FLICK_MH }
    };
    for (int i = 0; i < 6; i++) {
        const SkinSlotData *sl = &skin_slots[simple_map[i][0]];
        if (!sl->rgba) continue;
        void *tex = skin_create_tex(base, sl);
        if (!tex) continue;
        float ppu = skin_ppu_for_slot(sl, click_raw_w);
        built_note_sprites[simple_map[i][1]] =
                skin_create_sprite(base, tex, 0.f, 0.f, (float) sl->w, (float) sl->h, 0.5f, 0.5f, ppu);
    }

    /* 2. Normal Hold 3-slice (exact Phigros pivots: Head=(0.5,1.0), Body=(0.5,0.0), End=(0.5,0.0))
     * Note: InGameSkinHost already resamples Hold body vertically to exact 19.00 world units matching HoldEnd y=18.99,
     * and passes uploaded pixel heights directly in skin_hold_head / skin_hold_tail (sample_size == 1). */
    {
        const SkinSlotData *sl = &skin_slots[SKIN_SLOT_HOLD];
        if (sl->rgba && sl->h >= 8) {
            void *tex = skin_create_tex(base, sl);
            if (tex) {
                float ppu = skin_ppu_for_slot(sl, click_raw_w);
                float head_h = (float) skin_hold_head;
                float tail_h = (float) skin_hold_tail;
                if (head_h < 2.f) head_h = 2.f;
                if (tail_h < 2.f) tail_h = 2.f;
                if (head_h + tail_h >= (float) sl->h - 2.f) {
                    head_h = (float) sl->h * 0.10f;
                    tail_h = (float) sl->h * 0.10f;
                }
                float body_h = (float) sl->h - head_h - tail_h;
                /* Unity texture coords: y=0 is BOTTOM (Hold_Head), y=h-tail is TOP (Hold_End) */
                built_note_sprites[SP_HOLD_HEAD] =
                        skin_create_sprite(base, tex, 0.f, 0.f, (float) sl->w, head_h, 0.5f, 1.0f, ppu);
                built_note_sprites[SP_HOLD_BODY] =
                        skin_create_sprite(base, tex, 0.f, head_h, (float) sl->w, body_h, 0.5f, 0.0f, ppu);
                built_note_sprites[SP_HOLD_END] =
                        skin_create_sprite(base, tex, 0.f, head_h + body_h, (float) sl->w, tail_h, 0.5f, 0.0f, ppu);
            }
        }
    }

    /* 3. Double-press HoldHL 2-slice (HoldHL0=(0.5,1.0), HoldHL1=(0.5,0.0), resampled to exact 19.00 world units) */
    {
        const SkinSlotData *sl = &skin_slots[SKIN_SLOT_HOLD_MH];
        if (sl->rgba && sl->h >= 8) {
            void *tex = skin_create_tex(base, sl);
            if (tex) {
                float ppu = skin_ppu_for_slot(sl, click_raw_w);
                float head_h = (float) skin_hold_head_mh;
                float tail_h = (float) skin_hold_tail_mh;
                if (head_h < 2.f) head_h = 2.f;
                if (tail_h < 2.f) tail_h = 2.f;
                if (head_h + tail_h >= (float) sl->h - 2.f) {
                    head_h = (float) sl->h * 0.10f;
                    tail_h = (float) sl->h * 0.10f;
                }
                float body_h = (float) sl->h - head_h - tail_h;
                built_note_sprites[SP_HOLD_MH_HEAD] =
                        skin_create_sprite(base, tex, 0.f, 0.f, (float) sl->w, head_h, 0.5f, 1.0f, ppu);
                built_note_sprites[SP_HOLD_MH_BODY] =
                        skin_create_sprite(base, tex, 0.f, head_h, (float) sl->w, body_h, 0.5f, 0.0f, ppu);
            }
        }
    }

    /* 4. HitFX sprite sheet (fxCols x fxRows, top-to-bottom left-to-right, world size 2.56 * hitFxScale) */
    {
        const SkinSlotData *sl = &skin_slots[SKIN_SLOT_HIT_FX];
        if (sl->rgba && skin_fx_cols > 0 && skin_fx_rows > 0) {
            void *tex = skin_create_tex(base, sl);
            if (tex) {
                float cell_w = (float) sl->w / (float) skin_fx_cols;
                float cell_h = (float) sl->h / (float) skin_fx_rows;
                float fx_scale = (skin_hitfx_scale >= 0.2f && skin_hitfx_scale <= 3.0f) ? skin_hitfx_scale : 1.0f;
                float ppu = cell_w / (2.56f * fx_scale);
                int total = skin_fx_cols * skin_fx_rows;
                if (total > MAX_HITFX_FRAMES) total = MAX_HITFX_FRAMES;
                built_hitfx_count = 0;
                for (int idx = 0; idx < total; idx++) {
                    int col = idx % skin_fx_cols;
                    int row = idx / skin_fx_cols;
                    float rx = (float) col * cell_w;
                    /* Top row (row=0) lives at highest Y in Unity bottom-up textures */
                    float ry = (float) (skin_fx_rows - 1 - row) * cell_h;
                    void *fsp = skin_create_sprite(base, tex, rx, ry, cell_w, cell_h, 0.5f, 0.5f, ppu);
                    if (fsp) built_hitfx_sprites[built_hitfx_count++] = fsp;
                }
            }
        }
    }

    skin_built_gen = want_gen;
    int note_ok = 0;
    for (int i = 0; i < SP_NOTE_COUNT; i++) {
        if (skin_unity_obj_alive(built_note_sprites[i])) note_ok++;
    }
    LOG("in-game skin Unity sprites built (gen=%d notes=%d/%d hitFxFrames=%d clickPtr=%p)",
        want_gen, note_ok, SP_NOTE_COUNT, built_hitfx_count,
        built_note_sprites[SP_CLICK] ? *(void **)((char *)built_note_sprites[SP_CLICK] + 0x10) : NULL);
    pthread_mutex_unlock(&skin_lock);
}

static bool u16_equals_ascii(const Il2CppStringObj *s, const char *ascii) {
    if (!s || !ascii) return false;
    int len = (int) strlen(ascii);
    if (s->length != len) return false;
    for (int i = 0; i < len; i++) {
        if (s->chars[i] != (uint16_t) (unsigned char) ascii[i]) return false;
    }
    return true;
}

/* Classify a Phigros original Sprite* into our note index (0..10), HitFX frame (-100..-129), or -1. */
static int skin_classify_sprite(uintptr_t base, void *sp) {
    if (!sp) return -1;
    /* Check if this is already one of our custom sprites */
    for (int i = 0; i < SP_NOTE_COUNT; i++) {
        if (built_note_sprites[i] == sp) return -1;
    }
    for (int i = 0; i < built_hitfx_count; i++) {
        if (built_hitfx_sprites[i] == sp) return -1;
    }
    /* Fast O(1) direct-mapped cache lookup */
    uint32_t cidx = (uint32_t) (((uintptr_t) sp >> 4) & CACHE_MAP_MASK);
    if (sp_cache[cidx].orig_sp == sp) return sp_cache[cidx].kind;

    fn_obj_get_name getName = (fn_obj_get_name) (base + SKIN_RVA_OBJ_GET_NAME);
    Il2CppStringObj *nm = getName(sp, NULL);
    int kind = -1;
    if (nm && nm->length > 0) {
        if (u16_equals_ascii(nm, "Tap2") || u16_equals_ascii(nm, "Tap")) kind = SP_CLICK;
        else if (u16_equals_ascii(nm, "Tap2HL")) kind = SP_CLICK_MH;
        else if (u16_equals_ascii(nm, "Drag (1)") || u16_equals_ascii(nm, "Drag")) kind = SP_DRAG;
        else if (u16_equals_ascii(nm, "DragHL")) kind = SP_DRAG_MH;
        else if (u16_equals_ascii(nm, "Flick2") || u16_equals_ascii(nm, "Flick")) kind = SP_FLICK;
        else if (u16_equals_ascii(nm, "Flick2HL")) kind = SP_FLICK_MH;
        else if (u16_equals_ascii(nm, "Hold_Head")) kind = SP_HOLD_HEAD;
        else if (u16_equals_ascii(nm, "Hold")) kind = SP_HOLD_BODY;
        else if (u16_equals_ascii(nm, "Hold_End")) kind = SP_HOLD_END;
        else if (u16_equals_ascii(nm, "Hold2HL_0")) kind = SP_HOLD_MH_HEAD;
        else if (u16_equals_ascii(nm, "Hold2HL_1")) kind = SP_HOLD_MH_BODY;
        else if (u16_equals_ascii(nm, "JudgeLine")) kind = -200;
        else if (nm->length >= 7 && nm->length <= 9
                 && nm->chars[0] == 0x672Au /* 未 */
                 && nm->chars[1] == 0x6807u /* 标 */
                 && nm->chars[2] == 0x9898u /* 题 */
                 && nm->chars[3] == (uint16_t) '-'
                 && nm->chars[4] == (uint16_t) '1'
                 && nm->chars[5] == (uint16_t) '_') {
            int num = 0;
            bool ok = true;
            for (int k = 6; k < nm->length; k++) {
                uint16_t ch = nm->chars[k];
                if (ch < '0' || ch > '9') { ok = false; break; }
                num = num * 10 + (int) (ch - '0');
            }
            if (ok && num >= 0 && num < 30) {
                kind = -100 - num;
            }
        }
    }

    sp_cache[cidx].orig_sp = sp;
    sp_cache[cidx].kind = kind;
    return kind;
}

static void *skin_replacement_for_kind(int kind) {
    if (kind >= 0 && kind < SP_NOTE_COUNT) {
        return built_note_sprites[kind];
    }
    if (kind <= -100 && kind > -130 && built_hitfx_count > 0) {
        int orig_frame = -100 - kind; /* 0..29 */
        int mapped = (orig_frame * built_hitfx_count) / 30;
        if (mapped < 0) mapped = 0;
        if (mapped >= built_hitfx_count) mapped = built_hitfx_count - 1;
        return built_hitfx_sprites[mapped];
    }
    return NULL;
}

static int skin_patch_prefab_go(uintptr_t base, void *go) {
    if (!go || !sys_type_sr) return 0;
    fn_go_getcomps_ch2 getComps = (fn_go_getcomps_ch2) (base + SKIN_RVA_GO_GETCOMPS_CH2);
    fn_sr_get_sprite getSp = (fn_sr_get_sprite) (base + SKIN_RVA_SR_GET_SPRITE);
    Il2CppArrayObj *arr = getComps(go, sys_type_sr, true, NULL);
    if (!arr || arr->max_length == 0 || arr->max_length > 64) return 0;
    int patched = 0;
    for (uintptr_t i = 0; i < arr->max_length; i++) {
        void *sr = arr->vector[i];
        if (!sr) continue;
        void *cur = getSp(sr, NULL);
        int kind = skin_classify_sprite(base, cur);
        void *rep = skin_replacement_for_kind(kind);
        if (rep && rep != cur) {
            sr_set_sprite_original(sr, rep, NULL);
            patched++;
        }
    }
    return patched;
}

static void skin_apply_to_jlc(void *jlc) {
    if (!jlc || !il2cpp_base || !atomic_load_explicit(&skin_visual_active, memory_order_acquire)) return;
    if (in_skin_apply) return;
    in_skin_apply = true;

    skin_ensure_built_on_main_thread(il2cpp_base);

    /* Patch the 5 HL Sprite fields directly on JudgeLineControl BEFORE Start() creates notes */
    void **f_click_hl = (void **) ((char *) jlc + JLC_OFF_CLICK_HL);
    void **f_hold_hl0 = (void **) ((char *) jlc + JLC_OFF_HOLD_HL0);
    void **f_hold_hl1 = (void **) ((char *) jlc + JLC_OFF_HOLD_HL1);
    void **f_drag_hl  = (void **) ((char *) jlc + JLC_OFF_DRAG_HL);
    void **f_flick_hl = (void **) ((char *) jlc + JLC_OFF_FLICK_HL);

    if (built_note_sprites[SP_CLICK_MH])     *f_click_hl = built_note_sprites[SP_CLICK_MH];
    else if (built_note_sprites[SP_CLICK])   *f_click_hl = built_note_sprites[SP_CLICK];

    if (built_note_sprites[SP_HOLD_MH_HEAD]) *f_hold_hl0 = built_note_sprites[SP_HOLD_MH_HEAD];
    else if (built_note_sprites[SP_HOLD_HEAD]) *f_hold_hl0 = built_note_sprites[SP_HOLD_HEAD];

    if (built_note_sprites[SP_HOLD_MH_BODY]) *f_hold_hl1 = built_note_sprites[SP_HOLD_MH_BODY];
    else if (built_note_sprites[SP_HOLD_BODY]) *f_hold_hl1 = built_note_sprites[SP_HOLD_BODY];

    if (built_note_sprites[SP_DRAG_MH])      *f_drag_hl  = built_note_sprites[SP_DRAG_MH];
    else if (built_note_sprites[SP_DRAG])    *f_drag_hl  = built_note_sprites[SP_DRAG];

    if (built_note_sprites[SP_FLICK_MH])     *f_flick_hl = built_note_sprites[SP_FLICK_MH];
    else if (built_note_sprites[SP_FLICK])   *f_flick_hl = built_note_sprites[SP_FLICK];

    /* Patch the 4 note prefabs (Click / Drag / Hold / Flick GameObjects) */
    int p = 0;
    p += skin_patch_prefab_go(il2cpp_base, *(void **) ((char *) jlc + JLC_OFF_CLICK_GO));
    p += skin_patch_prefab_go(il2cpp_base, *(void **) ((char *) jlc + JLC_OFF_DRAG_GO));
    p += skin_patch_prefab_go(il2cpp_base, *(void **) ((char *) jlc + JLC_OFF_HOLD_GO));
    p += skin_patch_prefab_go(il2cpp_base, *(void **) ((char *) jlc + JLC_OFF_FLICK_GO));
    if (p > 0) {
        LOG("in-game skin patched JudgeLineControl prefabs=%d", p);
    }

    in_skin_apply = false;
}

static bool u16_starts_with_ascii(const Il2CppStringObj *s, const char *prefix) {
    if (!s || !prefix) return false;
    int len = (int) strlen(prefix);
    if (s->length < len) return false;
    for (int i = 0; i < len; i++) {
        uint16_t a = s->chars[i];
        uint16_t b = (uint16_t) (unsigned char) prefix[i];
        if (a >= 'A' && a <= 'Z') a += 32;
        if (b >= 'A' && b <= 'Z') b += 32;
        if (a != b) return false;
    }
    return true;
}

static void skin_release_audio_handles_locked(void) {
    if (p_gchandle_free) {
        for (int i = 0; i < skin_audio_handle_count; i++) {
            if (skin_audio_handles[i]) p_gchandle_free(skin_audio_handles[i]);
        }
    }
    skin_audio_handle_count = 0;
    memset(custom_unity_clips, 0, sizeof(custom_unity_clips));
    memset(custom_na_ptrs, 0, sizeof(custom_na_ptrs));
}

static void skin_pin_audio(void *obj) {
    if (!obj || !p_gchandle_new) return;
    if (skin_audio_handle_count < (int) (sizeof(skin_audio_handles) / sizeof(skin_audio_handles[0]))) {
        skin_audio_handles[skin_audio_handle_count++] = p_gchandle_new(obj, false);
    }
}

static void skin_ensure_audio_on_main_thread(uintptr_t base, void *seHint) {
    int curGen = atomic_load_explicit(&skin_audio_gen, memory_order_acquire);
    bool active = atomic_load_explicit(&skin_audio_active, memory_order_relaxed);
    if (curGen == skin_audio_built_gen && !active && !skin_na_applied && !skin_unity_audio_applied) return;
    if (!skin_ensure_il2cpp_api(base) || !cls_seplayer || !skin_p_class_get_field || !skin_p_field_static_val) return;

    pthread_mutex_lock(&skin_lock);
    curGen = atomic_load_explicit(&skin_audio_gen, memory_order_acquire);
    active = atomic_load_explicit(&skin_audio_active, memory_order_relaxed);

    void *fPlayer = skin_p_class_get_field(cls_seplayer, "player");
    void *fReady  = skin_p_class_get_field(cls_seplayer, "nativeAudioReady");
    void *fPtrs   = skin_p_class_get_field(cls_seplayer, "pointers");
    void *sePlayer = seHint;
    if (!sePlayer && fPlayer) skin_p_field_static_val(fPlayer, &sePlayer);
    bool naReady = false;
    if (fReady) skin_p_field_static_val(fReady, &naReady);
    Il2CppArrayObj *naPtrs = NULL;
    if (fPtrs) skin_p_field_static_val(fPtrs, &naPtrs);

    if (!active) {
        if (skin_audio_built_gen != curGen || skin_na_applied || skin_unity_audio_applied) {
            if (has_orig_na_ptrs && naPtrs && naPtrs->max_length >= 10) {
                for (int k = 0; k < 3; k++) {
                    if (orig_na_ptrs[k]) naPtrs->vector[7 + k] = orig_na_ptrs[k];
                }
            }
            if (has_orig_unity_clips && sePlayer && skin_unity_obj_alive(sePlayer)) {
                Il2CppArrayObj *aas = *(Il2CppArrayObj **) ((char *) sePlayer + 0x30);
                if (aas && aas->max_length >= 10) {
                    fn_skin_audiosrc_setclip setClip = (fn_skin_audiosrc_setclip) (base + SKIN_RVA_AUDIOSRC_SETCLIP);
                    for (int k = 0; k < 3; k++) {
                        void *aSrcObj = aas->vector[7 + k];
                        if (aSrcObj && orig_unity_clips[k]) {
                            *(void **) ((char *) aSrcObj + 0x28) = orig_unity_clips[k];
                            void *asrc = *(void **) ((char *) aSrcObj + 0x30);
                            if (asrc && skin_unity_obj_alive(asrc)) setClip(asrc, orig_unity_clips[k], NULL);
                        }
                    }
                }
            }
            if (skin_na_applied) {
                fn_na_unload unloadFn = (fn_na_unload) (base + SKIN_RVA_NA_UNLOAD);
                for (int k = 0; k < 3; k++) {
                    if (custom_na_ptrs[k]) unloadFn(custom_na_ptrs[k], NULL);
                }
            }
            skin_release_audio_handles_locked();
            skin_na_applied = false;
            skin_unity_audio_applied = false;
            skin_audio_built_gen = curGen;
        }
        pthread_mutex_unlock(&skin_lock);
        return;
    }

    /* Rebuild Unity AudioClips only when audio upload generation changes */
    if (curGen != skin_audio_built_gen && skin_p_string_new && skin_p_array_new && cls_skin_single) {
        if (has_orig_na_ptrs && naPtrs && naPtrs->max_length >= 10) {
            for (int k = 0; k < 3; k++) {
                if (orig_na_ptrs[k]) naPtrs->vector[7 + k] = orig_na_ptrs[k];
            }
        }
        if (skin_na_applied) {
            fn_na_unload unloadFn = (fn_na_unload) (base + SKIN_RVA_NA_UNLOAD);
            for (int k = 0; k < 3; k++) {
                if (custom_na_ptrs[k]) unloadFn(custom_na_ptrs[k], NULL);
            }
        }
        skin_release_audio_handles_locked();
        skin_na_applied = false;
        skin_unity_audio_applied = false;

        static const char *kNames[3] = {"pnx_hit_click", "pnx_hit_drag", "pnx_hit_flick"};
        fn_skin_audioclip_create5 createClip = (fn_skin_audioclip_create5) (base + SKIN_RVA_AUDIOCLIP_CREATE);
        fn_skin_audioclip_setdata2 setData = (fn_skin_audioclip_setdata2) (base + SKIN_RVA_AUDIOCLIP_SETDAT);

        for (int k = 0; k < 3; k++) {
            const SkinAudioPcm *src = &skin_audio_pcm[k];
            if (!src->pcm || src->total_samples <= 0 || src->ch <= 0 || src->rate <= 0) continue;
            int lenFrames = src->total_samples / src->ch;
            if (lenFrames <= 0) continue;
            void *clip = createClip(skin_p_string_new(kNames[k]), lenFrames, src->ch, src->rate, false, NULL);
            if (!clip || !skin_unity_obj_alive(clip)) continue;
            Il2CppArrayObj *arr = skin_p_array_new(cls_skin_single, (uintptr_t) src->total_samples);
            if (!arr) continue;
            memcpy(arr->vector, src->pcm, (size_t) src->total_samples * sizeof(float));
            if (setData(clip, arr, 0, NULL)) {
                skin_pin_audio(clip);
                custom_unity_clips[k] = clip;
            }
        }
        skin_audio_built_gen = curGen;
    }

    /* Lazily load & patch NativeAudio pointers whenever SEPlayer finishes initializing Oboe */
    if (naReady && naPtrs && naPtrs->max_length >= 10) {
        if (!has_orig_na_ptrs) {
            for (int k = 0; k < 3; k++) orig_na_ptrs[k] = naPtrs->vector[7 + k];
            has_orig_na_ptrs = true;
        }
        fn_na_load_clip loadNa = (fn_na_load_clip) (base + SKIN_RVA_NA_LOAD_CLIP);
        bool wasApplied = skin_na_applied;
        bool anyNa = false;
        for (int k = 0; k < 3; k++) {
            if (custom_unity_clips[k] && !custom_na_ptrs[k]) {
                void *naPtr = loadNa(custom_unity_clips[k], NULL);
                if (naPtr) {
                    skin_pin_audio(naPtr);
                    custom_na_ptrs[k] = naPtr;
                }
            }
            if (custom_na_ptrs[k]) {
                naPtrs->vector[7 + k] = custom_na_ptrs[k];
                anyNa = true;
            } else if (orig_na_ptrs[k]) {
                naPtrs->vector[7 + k] = orig_na_ptrs[k];
            }
        }
        skin_na_applied = anyNa;
        if (anyNa && !wasApplied) {
            LOG("in-game skin NativeAudio Oboe hit pointers active (%p/%p/%p)",
                custom_na_ptrs[0], custom_na_ptrs[1], custom_na_ptrs[2]);
        }
    }

    /* Also patch Unity AddressableAudioSource fallback clips for devices without NativeAudio */
    if (sePlayer && skin_unity_obj_alive(sePlayer)) {
        Il2CppArrayObj *aas = *(Il2CppArrayObj **) ((char *) sePlayer + 0x30);
        if (aas && aas->max_length >= 10) {
            if (!has_orig_unity_clips) {
                for (int k = 0; k < 3; k++) {
                    void *aSrcObj = aas->vector[7 + k];
                    orig_unity_clips[k] = aSrcObj ? *(void **) ((char *) aSrcObj + 0x28) : NULL;
                }
                has_orig_unity_clips = true;
            }
            fn_skin_audiosrc_setclip setClip = (fn_skin_audiosrc_setclip) (base + SKIN_RVA_AUDIOSRC_SETCLIP);
            bool anyUnity = false;
            for (int k = 0; k < 3; k++) {
                void *aSrcObj = aas->vector[7 + k];
                if (!aSrcObj) continue;
                void *targetClip = custom_unity_clips[k] ? custom_unity_clips[k] : orig_unity_clips[k];
                if (targetClip && *(void **) ((char *) aSrcObj + 0x28) != targetClip) {
                    *(void **) ((char *) aSrcObj + 0x28) = targetClip;
                    void *asrc = *(void **) ((char *) aSrcObj + 0x30);
                    if (asrc && skin_unity_obj_alive(asrc)) setClip(asrc, targetClip, NULL);
                }
                if (custom_unity_clips[k]) anyUnity = true;
            }
            skin_unity_audio_applied = anyUnity;
        }
    }

    pthread_mutex_unlock(&skin_lock);
}

static int skin_get_audio_mode(void) {
    if (!atomic_load_explicit(&skin_audio_active, memory_order_relaxed)) return 0;
    if (skin_na_applied) return 2;
    if (skin_unity_audio_applied) return 1;
    return 0;
}

static bool skin_try_play_custom_hit_audio(int idx) {
    /* Fallback SoundPool path used only before NativeAudio/AddressableAudioSource pointers become active. */
    if (!(idx == 7 || idx == 8 || idx == 9)) return false;
    if (!atomic_load_explicit(&skin_audio_active, memory_order_relaxed)) return false;
    if (!g_skin_jvm || !g_skin_host_cls || !g_play_hit_mid) return false;
    JNIEnv *env = NULL;
    bool attached = false;
    jint st = (*g_skin_jvm)->GetEnv(g_skin_jvm, (void **) &env, JNI_VERSION_1_6);
    if (st == JNI_EDETACHED) {
        if ((*g_skin_jvm)->AttachCurrentThread(g_skin_jvm, &env, NULL) == JNI_OK) {
            attached = true;
        }
    }
    if (!env) return false;
    jboolean played = (*env)->CallStaticBooleanMethod(env, g_skin_host_cls, g_play_hit_mid, (jint) idx);
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    if (attached) (*g_skin_jvm)->DetachCurrentThread(g_skin_jvm);
    return played == JNI_TRUE;
}

/* ---- Hook replacements ---- */

static void se_playhit_hook(void *se, int idx, const void *method) {
    if (idx >= 7 && idx <= 9 && il2cpp_base) {
        if (atomic_load_explicit(&skin_audio_active, memory_order_relaxed)) {
            skin_ensure_audio_on_main_thread(il2cpp_base, se);
            if (skin_audio_pcm[idx - 7].pcm && (skin_na_applied || skin_unity_audio_applied)) {
                se_playhit_original(se, idx, method);
                return;
            }
            if (skin_try_play_custom_hit_audio(idx)) return;
        } else if (skin_na_applied || skin_unity_audio_applied) {
            skin_ensure_audio_on_main_thread(il2cpp_base, se);
        }
    }
    se_playhit_original(se, idx, method);
}

static void se_playunityfx_hook(void *se, int idx, const void *method) {
    if (idx >= 7 && idx <= 9 && il2cpp_base) {
        if (atomic_load_explicit(&skin_audio_active, memory_order_relaxed)) {
            skin_ensure_audio_on_main_thread(il2cpp_base, se);
            if (skin_audio_pcm[idx - 7].pcm && skin_unity_audio_applied) {
                se_playunityfx_original(se, idx, method);
                return;
            }
            if (skin_try_play_custom_hit_audio(idx)) return;
        } else if (skin_na_applied || skin_unity_audio_applied) {
            skin_ensure_audio_on_main_thread(il2cpp_base, se);
        }
    }
    se_playunityfx_original(se, idx, method);
}

static void skin_dt_apply_color(void *sr, bool is_perf) {
    uint32_t argb = (uint32_t) (is_perf ? skin_perf_color : skin_good_color);
    UVec4 col = {
        ((argb >> 16) & 0xFFu) / 255.f,
        ((argb >> 8) & 0xFFu) / 255.f,
        (argb & 0xFFu) / 255.f,
        ((argb >> 24) & 0xFFu) / 255.f
    };
    if (col.w < 0.05f) col.w = 1.f;
    if (sr_set_color_original) {
        sr_set_color_original(sr, col, NULL);
    } else {
        fn_sr_set_color_inj setCol = sr_set_color_inj_original
                ? sr_set_color_inj_original
                : (fn_sr_set_color_inj) (il2cpp_base + SKIN_RVA_SR_SET_COLOR_INJ);
        setCol(sr, &col, NULL);
    }
}

static void skin_prepare_hitfx_prefab(uintptr_t base, void *prefabGo, bool isPerf) {
    if (!prefabGo || !base || in_skin_apply) return;
    if (!atomic_load_explicit(&skin_visual_active, memory_order_relaxed)) return;

    int curGen = atomic_load_explicit(&skin_pending_gen, memory_order_acquire);
    if (isPerf && prefabGo == last_perf_prefab_go && curGen == last_perf_prefab_gen && skin_built_gen == curGen) return;
    if (!isPerf && prefabGo == last_good_prefab_go && curGen == last_good_prefab_gen && skin_built_gen == curGen) return;

    in_skin_apply = true;
    skin_ensure_built_on_main_thread(base);
    if (built_hitfx_count > 0 && sys_type_sr && skin_unity_obj_alive(prefabGo)) {
        fn_go_getcomp_type getComp = (fn_go_getcomp_type) (base + SKIN_RVA_GO_GETCOMP_TYPE);
        if (sys_type_anim) {
            void *anim = getComp(prefabGo, sys_type_anim, NULL);
            if (anim && skin_unity_obj_alive(anim)) {
                fn_beh_set_enabled setEn = (fn_beh_set_enabled) (base + SKIN_RVA_BEH_SET_ENABLED);
                setEn(anim, false, NULL);
            }
        }
        void *sr = getComp(prefabGo, sys_type_sr, NULL);
        if (sr && skin_unity_obj_alive(sr)) {
            if (built_hitfx_sprites[0] && skin_unity_obj_alive(built_hitfx_sprites[0])) {
                sr_set_sprite_original(sr, built_hitfx_sprites[0], NULL);
            }
            skin_dt_apply_color(sr, isPerf);
        }
        if (isPerf) {
            last_perf_prefab_go = prefabGo;
            last_perf_prefab_gen = curGen;
        } else {
            last_good_prefab_go = prefabGo;
            last_good_prefab_gen = curGen;
        }
    }
    in_skin_apply = false;
}

static void dt_update_hook(void *dt, const void *method) {
    dt_update_original(dt, method);
    if (!dt || !il2cpp_base || in_skin_apply) return;
    if (!atomic_load_explicit(&skin_visual_active, memory_order_relaxed)) return;

    in_skin_apply = true;
    skin_ensure_built_on_main_thread(il2cpp_base);
    if (built_hitfx_count > 0 && sys_type_sr) {
        uint32_t hidx = (uint32_t) (((uintptr_t) dt >> 4) & 63u);
        HitFxCacheEntry *ent = &hitfx_cache[hidx];
        void *curNativePtr = *(void **) ((char *) dt + 0x10);
        bool needInit = (ent->dt != dt) || (ent->native_ptr != curNativePtr)
                || (ent->kind != 3 && (!ent->sr || !skin_unity_obj_alive(ent->sr)));

        if (needInit) {
            if (!skin_unity_obj_alive(dt)) {
                in_skin_apply = false;
                return;
            }
            fn_comp_get_go getGo = (fn_comp_get_go) (il2cpp_base + SKIN_RVA_COMP_GET_GO);
            fn_obj_get_name getName = (fn_obj_get_name) (il2cpp_base + SKIN_RVA_OBJ_GET_NAME);
            void *go = getGo(dt, NULL);
            if (!go || !skin_unity_obj_alive(go)) {
                in_skin_apply = false;
                return;
            }
            Il2CppStringObj *nm = getName(go, NULL);
            bool is_perf = u16_starts_with_ascii(nm, "perfect");
            bool is_good = !is_perf && u16_starts_with_ascii(nm, "good");
            ent->dt = dt;
            ent->native_ptr = curNativePtr;
            ent->last_frame = -1;
            if (!is_perf && !is_good) {
                ent->sr = NULL;
                ent->kind = 3;
                in_skin_apply = false;
                return;
            }
            fn_go_getcomp_type getComp = (fn_go_getcomp_type) (il2cpp_base + SKIN_RVA_GO_GETCOMP_TYPE);
            if (sys_type_anim) {
                void *anim = getComp(go, sys_type_anim, NULL);
                if (anim && skin_unity_obj_alive(anim)) {
                    fn_beh_set_enabled setEn = (fn_beh_set_enabled) (il2cpp_base + SKIN_RVA_BEH_SET_ENABLED);
                    setEn(anim, false, NULL);
                }
            }
            void *sr = getComp(go, sys_type_sr, NULL);
            ent->sr = sr;
            ent->kind = is_perf ? 1 : 2;
            if (sr && skin_unity_obj_alive(sr)) {
                skin_dt_apply_color(sr, is_perf);
            }
        }

        if (ent->kind == 1 || ent->kind == 2) {
            void *sr = ent->sr;
            if (sr && skin_unity_obj_alive(sr)) {
                float elapsed = *(float *) ((char *) dt + 0x20);
                float total = *(float *) ((char *) dt + 0x24);
                if (total < 0.05f) total = 0.5f;
                float prog = elapsed / total;
                if (prog < 0.f) prog = 0.f;
                if (prog >= 1.f) prog = 0.9999f;
                int frame = (int) (prog * (float) built_hitfx_count);
                if (frame < 0) frame = 0;
                if (frame >= built_hitfx_count) frame = built_hitfx_count - 1;
                if (frame != ent->last_frame) {
                    if (frame < ent->last_frame) {
                        /* Pooled DestroyThis restarted at t=0: re-apply HitFX tint cleanly */
                        skin_dt_apply_color(sr, ent->kind == 1);
                    }
                    void *fsp = built_hitfx_sprites[frame];
                    if (fsp && skin_unity_obj_alive(fsp)) {
                        sr_set_sprite_original(sr, fsp, NULL);
                        ent->last_frame = frame;
                    }
                }
            }
        }
    }
    in_skin_apply = false;
}

static void jlc_start_hook(void *jlc, const void *method) {
    if (il2cpp_base && (atomic_load_explicit(&skin_audio_active, memory_order_relaxed)
                        || skin_na_applied || skin_unity_audio_applied)) {
        skin_ensure_audio_on_main_thread(il2cpp_base, NULL);
    }
    skin_apply_to_jlc(jlc);
    jlc_start_original(jlc, method);
}

static bool skin_remap_judgeline_color(void *sr, const UVec4 *col, UVec4 *out) {
    if (!sr || !col || !out || !il2cpp_base || in_skin_apply
        || !atomic_load_explicit(&skin_visual_active, memory_order_relaxed)) {
        return false;
    }
    fn_sr_get_sprite getSp = (fn_sr_get_sprite) (il2cpp_base + SKIN_RVA_SR_GET_SPRITE);
    void *sp = getSp(sr, NULL);
    if (!sp || skin_classify_sprite(il2cpp_base, sp) != -200) return false;

    /* Verified Phigros 4.1.0 line colors: AP=(1.0, 1.0, 0.706), FC=(0.702, 0.925, 1.0). */
    bool is_ap = (col->x > 0.90f && col->y > 0.90f && col->z < 0.80f);
    bool is_fc = (!is_ap && col->x < 0.80f && col->y > 0.82f && col->z > 0.92f);
    if (!is_ap && !is_fc) return false;

    uint32_t argb = (uint32_t) (is_ap ? skin_perf_color : skin_good_color);
    out->x = ((argb >> 16) & 0xFFu) / 255.f;
    out->y = ((argb >> 8) & 0xFFu) / 255.f;
    out->z = (argb & 0xFFu) / 255.f;
    out->w = col->w;
    return true;
}

static void sr_set_color_hook(void *sr, UVec4 col, const void *method) {
    UVec4 mapped;
    if (skin_remap_judgeline_color(sr, &col, &mapped)) {
        sr_set_color_original(sr, mapped, method);
        return;
    }
    sr_set_color_original(sr, col, method);
}

static void sr_set_color_inj_hook(void *sr, const UVec4 *col, const void *method) {
    UVec4 mapped;
    if (skin_remap_judgeline_color(sr, col, &mapped)) {
        sr_set_color_inj_original(sr, &mapped, method);
        return;
    }
    sr_set_color_inj_original(sr, col, method);
}

static void sr_set_sprite_hook(void *sr, void *sp, const void *method) {
    if (sr && sp && il2cpp_base && !in_skin_apply
        && atomic_load_explicit(&skin_visual_active, memory_order_relaxed)) {
        in_skin_apply = true;
        if (atomic_load_explicit(&skin_pending_gen, memory_order_relaxed) != skin_built_gen) {
            skin_ensure_built_on_main_thread(il2cpp_base);
        }
        int kind = skin_classify_sprite(il2cpp_base, sp);
        void *rep = skin_replacement_for_kind(kind);
        if (rep) sp = rep;
        in_skin_apply = false;
    }
    sr_set_sprite_original(sr, sp, method);
}

#endif
