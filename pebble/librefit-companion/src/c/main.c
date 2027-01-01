/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Copyright (c) 2026. The LibreFit Contributors
 *
 * LibreFit is subject to additional terms covering author attribution and trademark usage;
 * see the ADDITIONAL_TERMS.md and TRADEMARK_POLICY.md files in the project root.
 */

/*
 * LibreFit companion watchapp.
 *
 * Shows the set the workout on the phone is at (exercise, load, repetitions, which set of how
 * many) and counts the rest timer down, vibrating when it is over. The buttons complete the set,
 * take the last completed one back and adjust or end the rest.
 *
 * The phone pushes the state through AppMessages (see PebbleSync.kt); there is no PebbleKit JS
 * on purpose, so that the messages go to the Android app. The watch counts the rest down on its
 * own, from the seconds it was sent, and the phone only sends again when the rest starts or
 * changes: a message every second would be wasteful and far too chatty over Bluetooth.
 */

#include <pebble.h>

// Message keys and commands, shared with the Android app: keep them in sync with the
// `messageKeys` of package.json, PebbleSync.kt and PebbleCommand.kt
#define KEY_EXERCISE_NAME 0
#define KEY_WEIGHT 1
#define KEY_REPS 2
#define KEY_SET_NUMBER 3
#define KEY_TOTAL_SETS 4
#define KEY_REST_SECONDS 5
#define KEY_ACTIVE 6
#define KEY_REST_TOTAL 7
#define KEY_IS_DURATION 8
#define KEY_COMMAND 9
#define KEY_SEQUENCE 10

#define CMD_COMPLETE_SET 1
#define CMD_UNDO_SET 2
#define CMD_REST_PLUS_TEN_SECONDS 3
#define CMD_REST_MINUS_TEN_SECONDS 4
#define CMD_END_REST 5

// The value of the ACTIVE key
#define STATE_IDLE 0
#define STATE_RUNNING 1
#define STATE_FINISHED 2

#define EXERCISE_NAME_MAX 64
#define WEIGHT_MAX 24

/** How long "GO!" stays on screen once the rest is over */
#define GO_FLASH_SECONDS 8

static const uint32_t INBOX_SIZE = 512;
static const uint32_t OUTBOX_SIZE = 128;

/** What the phone last told us, plus the rest counted down locally */
static struct {
  /** Whether a message has arrived since the watchapp was opened */
  bool loaded;
  /** One of STATE_IDLE, STATE_RUNNING, STATE_FINISHED */
  int state;
  char exercise_name[EXERCISE_NAME_MAX];
  char weight[WEIGHT_MAX];
  int reps;
  bool is_duration;
  int set_number;
  int total_sets;
  /** Seconds of rest left, counted down by the tick timer */
  int rest_remaining;
  /** How long the running rest is */
  int rest_total;
  /** The countdown reached zero, so "GO!" is shown until the flash runs out */
  bool rest_done;
  /** Seconds of "GO!" left on screen */
  int rest_done_seconds;
  /** The sequence of the state on screen, echoed back with every command */
  uint32_t sequence;
} s_state;

static struct {
  Window *window;
  TextLayer *title_layer;
  TextLayer *load_layer;
  TextLayer *set_layer;
  TextLayer *rest_layer;
  AppTimer *rest_timer;
} s_ui;

// TextLayers keep a pointer to the text they are given, so the formatted strings are built in
// these buffers rather than on the stack
static char s_title_text[EXERCISE_NAME_MAX];
static char s_load_text[64];
static char s_set_text[64];
static char s_rest_text[32];

#if defined(PBL_ROUND)
  // Chalk: the content has to stay inside the circle, so it is narrower and starts lower
  #define TITLE_FRAME GRect(10, 26, 160, 22)
  #define LOAD_FRAME GRect(6, 50, 168, 62)
  #define SET_FRAME GRect(10, 112, 160, 24)
  #define REST_FRAME GRect(10, 136, 160, 32)
#else
  #define TITLE_FRAME GRect(4, 2, 136, 22)
  #define LOAD_FRAME GRect(2, 24, 140, 62)
  #define SET_FRAME GRect(4, 88, 136, 32)
  #define REST_FRAME GRect(4, 124, 136, 44)
#endif

#if defined(PBL_COLOR)
  #define COLOR_TEXT GColorWhite
  #define COLOR_REST_GONE GColorSpringBud
  #define COLOR_REST_LOW GColorOrange
#else
  #define COLOR_TEXT GColorWhite
  #define COLOR_REST_GONE GColorWhite
  #define COLOR_REST_LOW GColorWhite
#endif

static void update_ui(void);

static void format_time(int seconds, char *buffer, size_t size) {
  if (seconds < 0) {
    seconds = 0;
  }
  snprintf(buffer, size, "%d:%02d", seconds / 60, seconds % 60);
}

/** Copies the string under [key] of the message into [destination], or empties it when absent */
static void copy_string(DictionaryIterator *iterator, uint32_t key, char *destination,
                        size_t size) {
  Tuple *tuple = dict_find(iterator, key);
  if (tuple == NULL) {
    destination[0] = '\0';
    return;
  }

  size_t length = tuple->length;
  if (length >= size) {
    length = size - 1;
  }
  memcpy(destination, tuple->value->cstring, length);
  destination[length] = '\0';
}

static void rest_tick(void *context);

/** Shows the "GO!" flash for the rest that has just ended */
static void mark_rest_done(void) {
  s_state.rest_done = true;
  s_state.rest_done_seconds = GO_FLASH_SECONDS;
}

/**
 * Starts the tick that counts the rest down, or the "GO!" flash out, cancelling the one that was
 * running. The timer is started by hand rather than repeating so that it stops on its own as soon
 * as there is nothing left to count, and the watch goes back to sleep.
 */
static void schedule_rest_timer(void) {
  if (s_ui.rest_timer != NULL) {
    app_timer_cancel(s_ui.rest_timer);
    s_ui.rest_timer = NULL;
  }
  if (s_state.rest_remaining > 0 || s_state.rest_done_seconds > 0) {
    s_ui.rest_timer = app_timer_register(1000, rest_tick, NULL);
  }
}

static void rest_tick(void *context) {
  s_ui.rest_timer = NULL;

  if (s_state.rest_remaining > 0) {
    s_state.rest_remaining--;
    if (s_state.rest_remaining == 0) {
      mark_rest_done();
      vibes_double_pulse();
    }
  } else if (s_state.rest_done_seconds > 0) {
    s_state.rest_done_seconds--;
    if (s_state.rest_done_seconds == 0) {
      s_state.rest_done = false;
    }
  }

  schedule_rest_timer();
  update_ui();
}

static void send_command(uint8_t command) {
  DictionaryIterator *iterator;
  if (app_message_outbox_begin(&iterator) != APP_MSG_OK) {
    return;
  }
  dict_write_uint8(iterator, KEY_COMMAND, command);
  dict_write_uint32(iterator, KEY_SEQUENCE, s_state.sequence);
  app_message_outbox_send();
}

static bool is_resting(void) {
  return s_state.loaded && s_state.state == STATE_RUNNING && s_state.rest_remaining > 0;
}

static void adjust_rest(int delta_seconds) {
  if (!is_resting()) {
    return;
  }

  int rest = s_state.rest_remaining + delta_seconds;
  if (rest <= 0) {
    rest = 0;
    mark_rest_done();
    vibes_double_pulse();
  }
  // Shown straight away, the phone confirms it with the rest it really has left
  s_state.rest_remaining = rest;
  schedule_rest_timer();
  update_ui();
  send_command(delta_seconds > 0 ? CMD_REST_PLUS_TEN_SECONDS : CMD_REST_MINUS_TEN_SECONDS);
}

static void end_rest(void) {
  if (!is_resting()) {
    return;
  }
  s_state.rest_remaining = 0;
  mark_rest_done();
  schedule_rest_timer();
  update_ui();
  send_command(CMD_END_REST);
}

static void select_click_handler(ClickRecognizerRef recognizer, void *context) {
  if (!s_state.loaded || s_state.state != STATE_RUNNING) {
    return;
  }
  vibes_short_pulse();
  send_command(CMD_COMPLETE_SET);
}

static void select_long_click_handler(ClickRecognizerRef recognizer, void *context) {
  if (!s_state.loaded || s_state.state != STATE_RUNNING) {
    return;
  }
  vibes_short_pulse();
  send_command(CMD_UNDO_SET);
}

static void up_click_handler(ClickRecognizerRef recognizer, void *context) {
  adjust_rest(10);
}

static void down_click_handler(ClickRecognizerRef recognizer, void *context) {
  adjust_rest(-10);
}

static void down_long_click_handler(ClickRecognizerRef recognizer, void *context) {
  end_rest();
}

static void click_config_provider(void *context) {
  window_single_click_subscribe(BUTTON_ID_SELECT, select_click_handler);
  window_long_click_subscribe(BUTTON_ID_SELECT, 500, select_long_click_handler, NULL);
  window_single_click_subscribe(BUTTON_ID_UP, up_click_handler);
  window_single_click_subscribe(BUTTON_ID_DOWN, down_click_handler);
  window_long_click_subscribe(BUTTON_ID_DOWN, 500, down_long_click_handler, NULL);
}

static void update_ui(void) {
  GColor rest_color = COLOR_TEXT;

  if (!s_state.loaded) {
    snprintf(s_title_text, sizeof(s_title_text), "LibreFit");
    s_load_text[0] = '\0';
    snprintf(s_set_text, sizeof(s_set_text), "Waiting for the phone");
    s_rest_text[0] = '\0';
  } else if (s_state.state == STATE_IDLE) {
    snprintf(s_title_text, sizeof(s_title_text), "LibreFit");
    snprintf(s_load_text, sizeof(s_load_text), "No workout");
    snprintf(s_set_text, sizeof(s_set_text), "Start one on the phone");
    s_rest_text[0] = '\0';
  } else if (s_state.state == STATE_FINISHED) {
    snprintf(s_title_text, sizeof(s_title_text), "LibreFit");
    snprintf(s_load_text, sizeof(s_load_text), "Done");
    snprintf(s_set_text, sizeof(s_set_text), "Workout complete");
    if (s_state.rest_remaining > 0) {
      snprintf(s_rest_text, sizeof(s_rest_text), "Rest %d:%02d", s_state.rest_remaining / 60,
               s_state.rest_remaining % 60);
    } else {
      s_rest_text[0] = '\0';
    }
  } else {
    snprintf(s_title_text, sizeof(s_title_text), "%s", s_state.exercise_name);

    if (s_state.is_duration) {
      format_time(s_state.reps, s_load_text, sizeof(s_load_text));
    } else if (s_state.weight[0] != '\0') {
      snprintf(s_load_text, sizeof(s_load_text), "%s x %d", s_state.weight, s_state.reps);
    } else {
      snprintf(s_load_text, sizeof(s_load_text), "%d reps", s_state.reps);
    }

    snprintf(s_set_text, sizeof(s_set_text), "Set %d/%d", s_state.set_number,
             s_state.total_sets);

    if (s_state.rest_remaining > 0) {
      snprintf(s_rest_text, sizeof(s_rest_text), "Rest %d:%02d", s_state.rest_remaining / 60,
               s_state.rest_remaining % 60);
      if (s_state.rest_remaining <= 10) {
        rest_color = COLOR_REST_LOW;
      }
    } else if (s_state.rest_done) {
      snprintf(s_rest_text, sizeof(s_rest_text), "GO!");
      rest_color = COLOR_REST_GONE;
    } else {
      s_rest_text[0] = '\0';
    }
  }

  text_layer_set_text(s_ui.title_layer, s_title_text);
  text_layer_set_text(s_ui.load_layer, s_load_text);
  text_layer_set_text(s_ui.set_layer, s_set_text);
  text_layer_set_text(s_ui.rest_layer, s_rest_text);
  text_layer_set_text_color(s_ui.rest_layer, rest_color);
}

static void inbox_received_handler(DictionaryIterator *iterator, void *context) {
  Tuple *tuple;

  if ((tuple = dict_find(iterator, KEY_ACTIVE)) != NULL) {
    s_state.state = (int)tuple->value->int32;
  }
  if ((tuple = dict_find(iterator, KEY_EXERCISE_NAME)) != NULL) {
    copy_string(iterator, KEY_EXERCISE_NAME, s_state.exercise_name,
                sizeof(s_state.exercise_name));
  }
  if ((tuple = dict_find(iterator, KEY_WEIGHT)) != NULL) {
    copy_string(iterator, KEY_WEIGHT, s_state.weight, sizeof(s_state.weight));
  }
  if ((tuple = dict_find(iterator, KEY_REPS)) != NULL) {
    s_state.reps = (int)tuple->value->int32;
  }
  if ((tuple = dict_find(iterator, KEY_IS_DURATION)) != NULL) {
    s_state.is_duration = tuple->value->int32 != 0;
  }
  if ((tuple = dict_find(iterator, KEY_SET_NUMBER)) != NULL) {
    s_state.set_number = (int)tuple->value->int32;
  }
  if ((tuple = dict_find(iterator, KEY_TOTAL_SETS)) != NULL) {
    s_state.total_sets = (int)tuple->value->int32;
  }
  if ((tuple = dict_find(iterator, KEY_REST_TOTAL)) != NULL) {
    s_state.rest_total = (int)tuple->value->int32;
  }
  if ((tuple = dict_find(iterator, KEY_SEQUENCE)) != NULL) {
    s_state.sequence = tuple->value->uint32;
  }
  if ((tuple = dict_find(iterator, KEY_REST_SECONDS)) != NULL) {
    int rest = (int)tuple->value->int32;

    // A rest that ends on the phone while it is still running here ends here too
    if (rest == 0 && s_state.rest_remaining > 0) {
      mark_rest_done();
      vibes_double_pulse();
    }
    if (rest > 0) {
      s_state.rest_done = false;
      s_state.rest_done_seconds = 0;
    }
    s_state.rest_remaining = rest;
    schedule_rest_timer();
  }

  s_state.loaded = true;
  update_ui();
}

static TextLayer *create_text_layer(GRect frame, const char *font_key, GTextAlignment alignment) {
  TextLayer *layer = text_layer_create(frame);
  text_layer_set_text_alignment(layer, alignment);
  text_layer_set_font(layer, fonts_get_system_font(font_key));
  text_layer_set_text_color(layer, COLOR_TEXT);
  text_layer_set_background_color(layer, GColorClear);
  text_layer_set_overflow_mode(layer, GTextOverflowModeTrailingEllipsis);
  layer_add_child(window_get_root_layer(s_ui.window), text_layer_get_layer(layer));
  return layer;
}

static void init(void) {
  memset(&s_state, 0, sizeof(s_state));
  s_state.state = STATE_IDLE;

  s_ui.window = window_create();
  window_set_background_color(s_ui.window, GColorBlack);
  window_set_click_config_provider(s_ui.window, click_config_provider);

  s_ui.title_layer = create_text_layer(TITLE_FRAME, FONT_KEY_GOTHIC_14_BOLD, GTextAlignmentCenter);
  s_ui.load_layer = create_text_layer(LOAD_FRAME, FONT_KEY_GOTHIC_28_BOLD, GTextAlignmentCenter);
  s_ui.set_layer = create_text_layer(SET_FRAME, FONT_KEY_GOTHIC_18, GTextAlignmentCenter);
  s_ui.rest_layer = create_text_layer(REST_FRAME, FONT_KEY_GOTHIC_28_BOLD, GTextAlignmentCenter);

  app_message_register_inbox_received(inbox_received_handler);
  app_message_open(INBOX_SIZE, OUTBOX_SIZE);

  update_ui();
  window_stack_push(s_ui.window, true);
}

static void deinit(void) {
  if (s_ui.rest_timer != NULL) {
    app_timer_cancel(s_ui.rest_timer);
    s_ui.rest_timer = NULL;
  }
  window_destroy(s_ui.window);
}

int main(void) {
  init();
  app_event_loop();
  deinit();
}
