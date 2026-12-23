#ifndef PHIGROS_NEXT_VERSION_SPEC_H
#define PHIGROS_NEXT_VERSION_SPEC_H

/* Per-game-build constants. Every field that the hook engine reads out of the
 * Unity heap is version specific, so a new Phigros build only needs one new
 * table here instead of edits scattered through module.c.
 *
 * Adding a build:
 *   1. run tools/adapt_version.py against the new APK -> hooks_<code>.h + catalog
 *   2. add the table entry below
 *   3. bump the version code accepted by Gate.java (it asks the native side)
 */
#include "hooks161.h"   /* struct HookSpec, hooks161[] for 4.1.0 (161) */
#include "hooks_163.h"  /* hooks163[] for 4.2.0 (163) */

typedef struct {
    unsigned long CH_RVA_AUDIOCLIP_CREATE5;
    unsigned long CH_RVA_AUDIOCLIP_SETDATA2;
    unsigned long CH_RVA_AUDIOSRC_SET_CLIP;
    unsigned long CH_RVA_AUDIO_SET_CLIP;
    unsigned long CH_RVA_AUDIO_SOURCE_PLAY;
    unsigned long CH_RVA_AUDIO_UPDATE;
    unsigned long CH_RVA_CHSEL_START;
    unsigned long CH_RVA_COMP_GET_TRANSFORM;
    unsigned long CH_RVA_GAMEINFO_AWAKE;
    unsigned long CH_RVA_GAMEINFO_GET_MAIN;
    unsigned long CH_RVA_GO_GET_TRANSFORM;
    unsigned long CH_RVA_GO_SET_ACTIVE;
    unsigned long CH_RVA_IMGLOW_SET_CODE;
    unsigned long CH_RVA_IMGLOW_SET_LOWRES;
    unsigned long CH_RVA_IMGLOW_SET_TRANS;
    unsigned long CH_RVA_IMG_CHECK_INIT;
    unsigned long CH_RVA_IMG_LOAD_MOVENEXT;
    unsigned long CH_RVA_IMG_SET_CODE;
    unsigned long CH_RVA_IMG_SET_ENABLED;
    unsigned long CH_RVA_IMG_SET_FILE;
    unsigned long CH_RVA_SONGBASE_MARKDIRTY;
    unsigned long CH_RVA_SONGSITEM_GETLSI;
    unsigned long CH_RVA_TEXTASSET_GET_TEXT;
    unsigned long CH_RVA_TR_GET_CHILD;
    unsigned long CH_RVA_TR_GET_CHILDCOUNT;
    unsigned long CH_RVA_TR_SET_SIBLING;
    unsigned long CH_RVA_UI_IMAGE_SET_SPRITE;
    unsigned long CH_RVA_UI_TEXT_SET_TEXT;
    unsigned long SKIN_RVA_AUDIOCLIP_CREATE;
    unsigned long SKIN_RVA_AUDIOCLIP_SETDAT;
    unsigned long SKIN_RVA_AUDIOSRC_SETCLIP;
    unsigned long SKIN_RVA_BEH_SET_ENABLED;
    unsigned long SKIN_RVA_COMP_GET_GO;
    unsigned long SKIN_RVA_DT_UPDATE;
    unsigned long SKIN_RVA_GO_GETCOMPS_CH2;
    unsigned long SKIN_RVA_GO_GETCOMP_TYPE;
    unsigned long SKIN_RVA_JLC_START;
    unsigned long SKIN_RVA_NA_LOAD_CLIP;
    unsigned long SKIN_RVA_NA_UNLOAD;
    unsigned long SKIN_RVA_OBJ_DDOL;
    unsigned long SKIN_RVA_OBJ_GET_NAME;
    unsigned long SKIN_RVA_OBJ_SET_HFLAGS;
    unsigned long SKIN_RVA_SE_PLAYHIT;
    unsigned long SKIN_RVA_SE_PLAYUNITYFX;
    unsigned long SKIN_RVA_SPRITE_CREATE;
    unsigned long SKIN_RVA_SR_GET_SPRITE;
    unsigned long SKIN_RVA_SR_SET_COLOR;
    unsigned long SKIN_RVA_SR_SET_COLOR_INJ;
    unsigned long SKIN_RVA_SR_SET_SPRITE;
    unsigned long SKIN_RVA_TEX_APPLY2;
    unsigned long SKIN_RVA_TEX_LOADRAW2;
    unsigned char ch_audio_setclip_prefix[16];
    unsigned char ch_audio_update_prefix[16];
    unsigned char ch_chsel_start_prefix[16];
    unsigned char ch_getlsi_prefix[16];
    unsigned char ch_gi_awake_prefix[16];
    unsigned char ch_img_load_movenext_prefix[16];
    unsigned char ch_img_setcode_prefix[16];
    unsigned char ch_imglow_setcode_prefix[16];
    unsigned char ch_imglow_setlowres_prefix[16];
    unsigned char ch_imglow_settrans_prefix[16];
    unsigned char ch_textasset_gettext_prefix[16];
    unsigned char dt_update_prefix[16];
    unsigned char jlc_start_prefix[16];
    unsigned char se_playhit_prefix[16];
    unsigned char se_playunityfx_prefix[16];
    unsigned char sr_set_color_inj_prefix[16];
    unsigned char sr_set_color_prefix[16];
    unsigned char sr_set_sprite_prefix[16];
} EngineOffsets;

static const EngineOffsets engine_offsets_161 = {
    .CH_RVA_AUDIOCLIP_CREATE5 = 0x3c17830UL,
    .CH_RVA_AUDIOCLIP_SETDATA2 = 0x3c175fcUL,
    .CH_RVA_AUDIOSRC_SET_CLIP = 0x3c186fcUL,
    .CH_RVA_AUDIO_SET_CLIP = 0x1db7c20UL,
    .CH_RVA_AUDIO_SOURCE_PLAY = 0x1db7f88UL,
    .CH_RVA_AUDIO_UPDATE = 0x1db80e0UL,
    .CH_RVA_CHSEL_START = 0x1d56090UL,
    .CH_RVA_COMP_GET_TRANSFORM = 0x3c5d878UL,
    .CH_RVA_GAMEINFO_AWAKE = 0x1cb9ac4UL,
    .CH_RVA_GAMEINFO_GET_MAIN = 0x1cb98c4UL,
    .CH_RVA_GO_GET_TRANSFORM = 0x3c60748UL,
    .CH_RVA_GO_SET_ACTIVE = 0x3c60884UL,
    .CH_RVA_IMGLOW_SET_CODE = 0x1daef28UL,
    .CH_RVA_IMGLOW_SET_LOWRES = 0x1db2280UL,
    .CH_RVA_IMGLOW_SET_TRANS = 0x1db235cUL,
    .CH_RVA_IMG_CHECK_INIT = 0x1db9374UL,
    .CH_RVA_IMG_LOAD_MOVENEXT = 0x1db9714UL,
    .CH_RVA_IMG_SET_CODE = 0x1daf02cUL,
    .CH_RVA_IMG_SET_ENABLED = 0x1db9320UL,
    .CH_RVA_IMG_SET_FILE = 0x1db9284UL,
    .CH_RVA_SONGBASE_MARKDIRTY = 0x1cb8a48UL,
    .CH_RVA_SONGSITEM_GETLSI = 0x1cb8ba0UL,
    .CH_RVA_TEXTASSET_GET_TEXT = 0x3c63990UL,
    .CH_RVA_TR_GET_CHILD = 0x3c6e71cUL,
    .CH_RVA_TR_GET_CHILDCOUNT = 0x3c6e0c8UL,
    .CH_RVA_TR_SET_SIBLING = 0x3c6e1b8UL,
    .CH_RVA_UI_IMAGE_SET_SPRITE = 0x3d013c8UL,
    .CH_RVA_UI_TEXT_SET_TEXT = 0x3e775ccUL,
    .SKIN_RVA_AUDIOCLIP_CREATE = 0x3c17830UL,
    .SKIN_RVA_AUDIOCLIP_SETDAT = 0x3c175fcUL,
    .SKIN_RVA_AUDIOSRC_SETCLIP = 0x3c186fcUL,
    .SKIN_RVA_BEH_SET_ENABLED = 0x3c5cdf8UL,
    .SKIN_RVA_COMP_GET_GO = 0x3c5d8b4UL,
    .SKIN_RVA_DT_UPDATE = 0x1d7323cUL,
    .SKIN_RVA_GO_GETCOMPS_CH2 = 0x3c5ffd8UL,
    .SKIN_RVA_GO_GETCOMP_TYPE = 0x3c5d968UL,
    .SKIN_RVA_JLC_START = 0x1d780b4UL,
    .SKIN_RVA_NA_LOAD_CLIP = 0x1dc76e8UL,
    .SKIN_RVA_NA_UNLOAD = 0x1dc90a8UL,
    .SKIN_RVA_OBJ_DDOL = 0x3c656c4UL,
    .SKIN_RVA_OBJ_GET_NAME = 0x3c648bcUL,
    .SKIN_RVA_OBJ_SET_HFLAGS = 0x3c6573cUL,
    .SKIN_RVA_SE_PLAYHIT = 0x1cc8398UL,
    .SKIN_RVA_SE_PLAYUNITYFX = 0x1cc8770UL,
    .SKIN_RVA_SPRITE_CREATE = 0x3c6fc8cUL,
    .SKIN_RVA_SR_GET_SPRITE = 0x3c6ee28UL,
    .SKIN_RVA_SR_SET_COLOR = 0x3c6f1e8UL,
    .SKIN_RVA_SR_SET_COLOR_INJ = 0x3c6f23cUL,
    .SKIN_RVA_SR_SET_SPRITE = 0x3c6ee64UL,
    .SKIN_RVA_TEX_APPLY2 = 0x3c48b10UL,
    .SKIN_RVA_TEX_LOADRAW2 = 0x3c4889cUL,
    .ch_audio_setclip_prefix = { 0xfe, 0x57, 0xbe, 0xa9, 0xf4, 0x4f, 0x01, 0xa9, 0xf5, 0x35, 0x01, 0xd0, 0xa8, 0xd6, 0x7a, 0x39 },
    .ch_audio_update_prefix = { 0xeb, 0x2b, 0xbb, 0x6d, 0xe9, 0x23, 0x01, 0x6d, 0xfe, 0x5f, 0x02, 0xa9, 0xf6, 0x57, 0x03, 0xa9 },
    .ch_chsel_start_prefix = { 0xff, 0x83, 0x02, 0xd1, 0xe9, 0x23, 0x03, 0x6d, 0xfd, 0x7b, 0x04, 0xa9, 0xfc, 0x6f, 0x05, 0xa9 },
    .ch_getlsi_prefix = { 0xff, 0x43, 0x01, 0xd1, 0xfe, 0x67, 0x01, 0xa9, 0xf8, 0x5f, 0x02, 0xa9, 0xf6, 0x57, 0x03, 0xa9 },
    .ch_gi_awake_prefix = { 0xff, 0xc3, 0x03, 0xd1, 0xfd, 0x7b, 0x09, 0xa9, 0xfc, 0x6f, 0x0a, 0xa9, 0xfa, 0x67, 0x0b, 0xa9 },
    .ch_img_load_movenext_prefix = { 0xfe, 0x5f, 0xbd, 0xa9, 0xf6, 0x57, 0x01, 0xa9, 0xf4, 0x4f, 0x02, 0xa9, 0xf4, 0x35, 0x01, 0x90 },
    .ch_img_setcode_prefix = { 0xfe, 0x0f, 0x1d, 0xf8, 0xf6, 0x57, 0x01, 0xa9, 0xf4, 0x4f, 0x02, 0xa9, 0x08, 0x1c, 0x40, 0xf9 },
    .ch_imglow_setcode_prefix = { 0xfe, 0x0f, 0x1d, 0xf8, 0xf6, 0x57, 0x01, 0xa9, 0xf4, 0x4f, 0x02, 0xa9, 0x36, 0x36, 0x01, 0xf0 },
    .ch_imglow_setlowres_prefix = { 0xfe, 0x0f, 0x1d, 0xf8, 0xf6, 0x57, 0x01, 0xa9, 0xf4, 0x4f, 0x02, 0xa9, 0x16, 0x36, 0x01, 0xf0 },
    .ch_imglow_settrans_prefix = { 0xe8, 0x0f, 0x1d, 0xfc, 0xfe, 0x07, 0x00, 0xf9, 0xf6, 0x57, 0x01, 0xa9, 0xf4, 0x4f, 0x02, 0xa9 },
    .ch_textasset_gettext_prefix = { 0xfe, 0x0f, 0x1e, 0xf8, 0xf4, 0x4f, 0x01, 0xa9, 0x14, 0x41, 0x00, 0x90, 0x88, 0x42, 0x41, 0x39 },
    .dt_update_prefix = { 0xe8, 0x0f, 0x1e, 0xfc, 0xfe, 0x07, 0x00, 0xf9, 0xf4, 0x4f, 0x01, 0xa9, 0x14, 0x38, 0x01, 0xd0 },
    .jlc_start_prefix = { 0xe8, 0x0f, 0x1e, 0xfc, 0xfe, 0x07, 0x00, 0xf9, 0xf4, 0x4f, 0x01, 0xa9, 0xf4, 0x37, 0x01, 0xb0 },
    .se_playhit_prefix = { 0xff, 0x03, 0x01, 0xd1, 0xfe, 0x5f, 0x01, 0xa9, 0xf6, 0x57, 0x02, 0xa9, 0xf4, 0x4f, 0x03, 0xa9 },
    .se_playunityfx_prefix = { 0xfe, 0x57, 0xbe, 0xa9, 0xf4, 0x4f, 0x01, 0xa9, 0x74, 0x3d, 0x01, 0xb0, 0x88, 0x32, 0x5a, 0x39 },
    .sr_set_color_inj_prefix = { 0xfe, 0x57, 0xbe, 0xa9, 0xf4, 0x4f, 0x01, 0xa9, 0xb5, 0x40, 0x00, 0x90, 0xa2, 0xce, 0x43, 0xf9 },
    .sr_set_color_prefix = { 0xff, 0xc3, 0x00, 0xd1, 0xfe, 0x0b, 0x00, 0xf9, 0xf4, 0x4f, 0x02, 0xa9, 0xb4, 0x40, 0x00, 0x90 },
    .sr_set_sprite_prefix = { 0xfe, 0x57, 0xbe, 0xa9, 0xf4, 0x4f, 0x01, 0xa9, 0xb5, 0x40, 0x00, 0xb0, 0xa2, 0x7e, 0x43, 0xf9 },
};

static const EngineOffsets engine_offsets_163 = {
    .CH_RVA_AUDIOCLIP_CREATE5 = 0x3c1844cUL,
    .CH_RVA_AUDIOCLIP_SETDATA2 = 0x3c18218UL,
    .CH_RVA_AUDIOSRC_SET_CLIP = 0x3c19318UL,
    .CH_RVA_AUDIO_SET_CLIP = 0x1db87acUL,
    .CH_RVA_AUDIO_SOURCE_PLAY = 0x1db8b14UL,
    .CH_RVA_AUDIO_UPDATE = 0x1db8c6cUL,
    .CH_RVA_CHSEL_START = 0x1d56588UL,
    .CH_RVA_COMP_GET_TRANSFORM = 0x3c5e494UL,
    .CH_RVA_GAMEINFO_AWAKE = 0x1cb9ee4UL,
    .CH_RVA_GAMEINFO_GET_MAIN = 0x1cb9ce4UL,
    .CH_RVA_GO_GET_TRANSFORM = 0x3c61364UL,
    .CH_RVA_GO_SET_ACTIVE = 0x3c614a0UL,
    .CH_RVA_IMGLOW_SET_CODE = 0x1dafab4UL,
    .CH_RVA_IMGLOW_SET_LOWRES = 0x1db2e0cUL,
    .CH_RVA_IMGLOW_SET_TRANS = 0x1db2ee8UL,
    .CH_RVA_IMG_CHECK_INIT = 0x1db9f00UL,
    .CH_RVA_IMG_LOAD_MOVENEXT = 0x1dba2a0UL,
    .CH_RVA_IMG_SET_CODE = 0x1dafbb8UL,
    .CH_RVA_IMG_SET_ENABLED = 0x1db9eacUL,
    .CH_RVA_IMG_SET_FILE = 0x1db9e10UL,
    .CH_RVA_SONGBASE_MARKDIRTY = 0x1cb8e18UL,
    .CH_RVA_SONGSITEM_GETLSI = 0x1cb8f70UL,
    .CH_RVA_TEXTASSET_GET_TEXT = 0x3c645acUL,
    .CH_RVA_TR_GET_CHILD = 0x3c6f338UL,
    .CH_RVA_TR_GET_CHILDCOUNT = 0x3c6ece4UL,
    .CH_RVA_TR_SET_SIBLING = 0x3c6edd4UL,
    .CH_RVA_UI_IMAGE_SET_SPRITE = 0x3d01fe4UL,
    .CH_RVA_UI_TEXT_SET_TEXT = 0x3e781e8UL,
    .SKIN_RVA_AUDIOCLIP_CREATE = 0x3c1844cUL,
    .SKIN_RVA_AUDIOCLIP_SETDAT = 0x3c18218UL,
    .SKIN_RVA_AUDIOSRC_SETCLIP = 0x3c19318UL,
    .SKIN_RVA_BEH_SET_ENABLED = 0x3c5da14UL,
    .SKIN_RVA_COMP_GET_GO = 0x3c5e4d0UL,
    .SKIN_RVA_DT_UPDATE = 0x1d73734UL,
    .SKIN_RVA_GO_GETCOMPS_CH2 = 0x3c60bf4UL,
    .SKIN_RVA_GO_GETCOMP_TYPE = 0x3c5e584UL,
    .SKIN_RVA_JLC_START = 0x1d785dcUL,
    .SKIN_RVA_NA_LOAD_CLIP = 0x1dc8304UL,
    .SKIN_RVA_NA_UNLOAD = 0x1dc9cc4UL,
    .SKIN_RVA_OBJ_DDOL = 0x3c662e0UL,
    .SKIN_RVA_OBJ_GET_NAME = 0x3c654d8UL,
    .SKIN_RVA_OBJ_SET_HFLAGS = 0x3c66358UL,
    .SKIN_RVA_SE_PLAYHIT = 0x1cc886cUL,
    .SKIN_RVA_SE_PLAYUNITYFX = 0x1cc8c44UL,
    .SKIN_RVA_SPRITE_CREATE = 0x3c708a8UL,
    .SKIN_RVA_SR_GET_SPRITE = 0x3c6fa44UL,
    .SKIN_RVA_SR_SET_COLOR = 0x3c6fe04UL,
    .SKIN_RVA_SR_SET_COLOR_INJ = 0x3c6fe58UL,
    .SKIN_RVA_SR_SET_SPRITE = 0x3c6fa80UL,
    .SKIN_RVA_TEX_APPLY2 = 0x3c4972cUL,
    .SKIN_RVA_TEX_LOADRAW2 = 0x3c494b8UL,
    .ch_audio_setclip_prefix = { 0xfe, 0x57, 0xbe, 0xa9, 0xf4, 0x4f, 0x01, 0xa9, 0xf5, 0x35, 0x01, 0xd0, 0xa8, 0x9e, 0x79, 0x39 },
    .ch_audio_update_prefix = { 0xeb, 0x2b, 0xbb, 0x6d, 0xe9, 0x23, 0x01, 0x6d, 0xfe, 0x5f, 0x02, 0xa9, 0xf6, 0x57, 0x03, 0xa9 },
    .ch_chsel_start_prefix = { 0xff, 0x83, 0x02, 0xd1, 0xe9, 0x23, 0x03, 0x6d, 0xfd, 0x7b, 0x04, 0xa9, 0xfc, 0x6f, 0x05, 0xa9 },
    .ch_getlsi_prefix = { 0xfe, 0x0f, 0x1b, 0xf8, 0xfa, 0x67, 0x01, 0xa9, 0xf8, 0x5f, 0x02, 0xa9, 0xf6, 0x57, 0x03, 0xa9 },
    .ch_gi_awake_prefix = { 0xff, 0xc3, 0x03, 0xd1, 0xfd, 0x7b, 0x09, 0xa9, 0xfc, 0x6f, 0x0a, 0xa9, 0xfa, 0x67, 0x0b, 0xa9 },
    .ch_img_load_movenext_prefix = { 0xfe, 0x5f, 0xbd, 0xa9, 0xf6, 0x57, 0x01, 0xa9, 0xf4, 0x4f, 0x02, 0xa9, 0xf4, 0x35, 0x01, 0x90 },
    .ch_img_setcode_prefix = { 0xfe, 0x0f, 0x1d, 0xf8, 0xf6, 0x57, 0x01, 0xa9, 0xf4, 0x4f, 0x02, 0xa9, 0x08, 0x1c, 0x40, 0xf9 },
    .ch_imglow_setcode_prefix = { 0xfe, 0x0f, 0x1d, 0xf8, 0xf6, 0x57, 0x01, 0xa9, 0xf4, 0x4f, 0x02, 0xa9, 0x36, 0x36, 0x01, 0xf0 },
    .ch_imglow_setlowres_prefix = { 0xfe, 0x0f, 0x1d, 0xf8, 0xf6, 0x57, 0x01, 0xa9, 0xf4, 0x4f, 0x02, 0xa9, 0x36, 0x36, 0x01, 0x90 },
    .ch_imglow_settrans_prefix = { 0xe8, 0x0f, 0x1d, 0xfc, 0xfe, 0x07, 0x00, 0xf9, 0xf6, 0x57, 0x01, 0xa9, 0xf4, 0x4f, 0x02, 0xa9 },
    .ch_textasset_gettext_prefix = { 0xfe, 0x0f, 0x1e, 0xf8, 0xf4, 0x4f, 0x01, 0xa9, 0x14, 0x41, 0x00, 0x90, 0x88, 0x22, 0x40, 0x39 },
    .dt_update_prefix = { 0xe8, 0x0f, 0x1e, 0xfc, 0xfe, 0x07, 0x00, 0xf9, 0xf4, 0x4f, 0x01, 0xa9, 0x14, 0x38, 0x01, 0xf0 },
    .jlc_start_prefix = { 0xe8, 0x0f, 0x1e, 0xfc, 0xfe, 0x07, 0x00, 0xf9, 0xf4, 0x4f, 0x01, 0xa9, 0xf4, 0x37, 0x01, 0xd0 },
    .se_playhit_prefix = { 0xff, 0x03, 0x01, 0xd1, 0xfe, 0x5f, 0x01, 0xa9, 0xf6, 0x57, 0x02, 0xa9, 0xf4, 0x4f, 0x03, 0xa9 },
    .se_playunityfx_prefix = { 0xfe, 0x57, 0xbe, 0xa9, 0xf4, 0x4f, 0x01, 0xa9, 0x74, 0x3d, 0x01, 0xd0, 0x88, 0xf2, 0x58, 0x39 },
    .sr_set_color_inj_prefix = { 0xfe, 0x57, 0xbe, 0xa9, 0xf4, 0x4f, 0x01, 0xa9, 0xb5, 0x40, 0x00, 0xb0, 0xa2, 0xaa, 0x43, 0xf9 },
    .sr_set_color_prefix = { 0xff, 0xc3, 0x00, 0xd1, 0xfe, 0x0b, 0x00, 0xf9, 0xf4, 0x4f, 0x02, 0xa9, 0xb4, 0x40, 0x00, 0xb0 },
    .sr_set_sprite_prefix = { 0xfe, 0x57, 0xbe, 0xa9, 0xf4, 0x4f, 0x01, 0xa9, 0xb5, 0x40, 0x00, 0xb0, 0xa2, 0x5a, 0x43, 0xf9 },
};

typedef struct {
    int version_code;
    const char *label;

    /* Gameplay hook table (9 entries: click/drag/flick/hold/record/perfect/result/miss/good). */
    const struct HookSpec *hooks;
    int hook_count;
    int idx_perfect;
    int idx_result;
    int idx_miss;
    int idx_good;

    /* Bad is hooked separately because 4.1.0 keeps it outside the audited set. */
    unsigned long bad_rva;
    const unsigned char *bad_prefix;
    unsigned relocate_bad;

    /* 1 when the skin / custom-chapter engines (their own RVA tables) are
     * recovered for this build. They are independent of the gameplay hooks, so
     * a fresh build can ship with gameplay support first. */
    int ext_engines;

    /* Skin / custom-chapter engine RVA + prologue table for this build. */
    const EngineOffsets *eng;

    /* ScoreControl field offsets. */
    unsigned sc_combo, sc_is_ap, sc_is_fc, sc_max_combo;
    unsigned sc_perfect, sc_good, sc_bad, sc_miss;
    unsigned sc_early, sc_late;

    /* LevelResultInfo field offsets. */
    unsigned res_score, res_percent;
    unsigned res_perfect, res_good, res_bad, res_miss;
    unsigned res_early, res_late, res_max_combo;
} VersionSpec;

static const unsigned char bad_prefix_410[16] = {
    0xe9,0x23,0xbd,0x6d,0xfe,0x0b,0x00,0xf9,0xf4,0x4f,0x02,0xa9,0x74,0x37,0x01,0x90};
static const unsigned char bad_prefix_420[16] = {
    0xe9,0x23,0xbd,0x6d,0xfe,0x0b,0x00,0xf9,0xf4,0x4f,0x02,0xa9,0x74,0x37,0x01,0x90};

static const VersionSpec version_specs[] = {
    {
        .version_code = 161,
        .label = "4.1.0 (161)",
        .hooks = hooks161,
        .hook_count = HOOK_COUNT,
        .idx_perfect = HOOK_PERFECT,
        .idx_result = HOOK_RESULT,
        .idx_miss = HOOK_MISS,
        .idx_good = HOOK_GOOD,
        .bad_rva = 0x1d89dccUL,
        .bad_prefix = bad_prefix_410,
        .relocate_bad = 8,
        .ext_engines = 1,
        .eng = &engine_offsets_161,
        .sc_combo = 0x4c, .sc_is_ap = 0x50, .sc_is_fc = 0x51, .sc_max_combo = 0x54,
        .sc_perfect = 0x58, .sc_good = 0x5c, .sc_bad = 0x60, .sc_miss = 0x64,
        .sc_early = 0x68, .sc_late = 0x6c,
        .res_score = 0x10, .res_percent = 0x18,
        .res_perfect = 0x1c, .res_good = 0x20, .res_bad = 0x24, .res_miss = 0x28,
        .res_early = 0x2c, .res_late = 0x30, .res_max_combo = 0x34,
    },
    {
        .version_code = 163,
        .label = "4.2.0 (163)",
        .hooks = hooks163,
        .hook_count = HOOK_COUNT,
        .idx_perfect = HOOK_PERFECT,
        .idx_result = HOOK_RESULT,
        .idx_miss = HOOK_MISS,
        .idx_good = HOOK_GOOD,
        .bad_rva = 0x1d8acbcUL,
        .bad_prefix = bad_prefix_420,
        .relocate_bad = 8,
        .ext_engines = 1,
        .eng = &engine_offsets_163,
        .sc_combo = 0x4c, .sc_is_ap = 0x50, .sc_is_fc = 0x51, .sc_max_combo = 0x54,
        .sc_perfect = 0x58, .sc_good = 0x5c, .sc_bad = 0x60, .sc_miss = 0x64,
        .sc_early = 0x68, .sc_late = 0x6c,
        .res_score = 0x10, .res_percent = 0x18,
        .res_perfect = 0x1c, .res_good = 0x20, .res_bad = 0x24, .res_miss = 0x28,
        .res_early = 0x2c, .res_late = 0x30, .res_max_combo = 0x34,
    },
};

#define VERSION_SPEC_COUNT ((int) (sizeof(version_specs) / sizeof(version_specs[0])))

static inline const VersionSpec *version_spec_for(int version_code) {
    for (int i = 0; i < VERSION_SPEC_COUNT; i++) {
        if (version_specs[i].version_code == version_code) return &version_specs[i];
    }
    return 0;
}

#endif
