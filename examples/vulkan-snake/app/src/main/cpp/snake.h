#ifndef RAINBOW_SNAKE_H
#define RAINBOW_SNAKE_H
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif
#define SNAKE_COLS 24
#define SNAKE_ROWS 24
#define SNAKE_MAX (SNAKE_COLS * SNAKE_ROWS)
#define SNAKE_HEADER 16
typedef struct {
    int length, direction, pending, score, alive, wrap, grid, food_x, food_y, ticks;
    uint32_t random;
    int x[SNAKE_MAX], y[SNAKE_MAX];
} SnakeState;
void snake_reset(SnakeState *game, uint32_t seed, int wrap, int grid);
void snake_turn(SnakeState *game, int direction);
int snake_step(SnakeState *game);
void snake_color(int index, float color[4]);
int snake_encode(const SnakeState *game, int *output);
int snake_restore(SnakeState *game, const int *input, int count);
#ifdef __cplusplus
}
#endif
#endif
