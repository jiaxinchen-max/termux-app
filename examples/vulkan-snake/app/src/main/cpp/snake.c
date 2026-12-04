#include "snake.h"
#include <string.h>
#include <math.h>

static uint32_t random_next(SnakeState *g) { uint32_t x=g->random; x^=x<<13; x^=x>>17; x^=x<<5; return g->random=x?x:0x12345678u; }
static int occupied(const SnakeState *g,int x,int y,int count) {for(int i=0;i<count;i++)if(g->x[i]==x&&g->y[i]==y)return 1;return 0;}
static void food_next(SnakeState *g) {
    if(g->length==SNAKE_MAX){g->food_x=-1;g->food_y=-1;g->alive=0;return;}
    int start=(int)(random_next(g)%SNAKE_MAX);
    for(int i=0;i<SNAKE_MAX;i++){int n=(start+i)%SNAKE_MAX,x=n%SNAKE_COLS,y=n/SNAKE_COLS;if(!occupied(g,x,y,g->length)){g->food_x=x;g->food_y=y;return;}}
}
void snake_reset(SnakeState *g,uint32_t seed,int wrap,int grid) {
    memset(g,0,sizeof(*g));g->length=5;g->direction=g->pending=1;g->alive=1;g->random=seed?seed:123456789u;g->wrap=!!wrap;g->grid=!!grid;
    for(int i=0;i<g->length;i++){g->x[i]=8-i;g->y[i]=12;}g->food_x=11;g->food_y=12;
}
void snake_turn(SnakeState *g,int direction) {if(direction>=0&&direction<4&&direction!=(g->direction+2)%4)g->pending=direction;}
int snake_step(SnakeState *g) {
    static const int dx[]={0,1,0,-1},dy[]={-1,0,1,0};if(!g->alive)return -1;g->direction=g->pending;
    int x=g->x[0]+dx[g->direction],y=g->y[0]+dy[g->direction];
    if(g->wrap){x=(x+SNAKE_COLS)%SNAKE_COLS;y=(y+SNAKE_ROWS)%SNAKE_ROWS;}
    else if(x<0||x>=SNAKE_COLS||y<0||y>=SNAKE_ROWS){g->alive=0;return -1;}
    int ate=x==g->food_x&&y==g->food_y;
    if(occupied(g,x,y,g->length-(ate?0:1))){g->alive=0;return -1;}
    if(ate&&g->length<SNAKE_MAX)g->length++;
    for(int i=g->length-1;i>0;i--){g->x[i]=g->x[i-1];g->y[i]=g->y[i-1];}
    g->x[0]=x;g->y[0]=y;g->ticks++;if(ate){g->score+=10;food_next(g);}return ate;
}
void snake_color(int index,float c[4]) {
    float h=fmodf(0.04f+(float)index*0.61803398875f,1.f)*6.f,f=h-floorf(h),v=0.96f,p=v*0.18f,q=v*(1.f-0.82f*f),t=v*(1.f-0.82f*(1.f-f));
    switch((int)h%6){case 0:c[0]=v;c[1]=t;c[2]=p;break;case 1:c[0]=q;c[1]=v;c[2]=p;break;case 2:c[0]=p;c[1]=v;c[2]=t;break;case 3:c[0]=p;c[1]=q;c[2]=v;break;case 4:c[0]=t;c[1]=p;c[2]=v;break;default:c[0]=v;c[1]=p;c[2]=q;}c[3]=1.f;
}
int snake_encode(const SnakeState *g,int *v) {
    v[0]=0x534e4b31;v[1]=SNAKE_COLS;v[2]=SNAKE_ROWS;v[3]=g->length;v[4]=g->direction;v[5]=g->pending;v[6]=g->score;v[7]=g->alive;v[8]=g->wrap;v[9]=g->grid;v[10]=(int)g->random;v[11]=g->food_x;v[12]=g->food_y;v[13]=g->ticks;v[14]=0;v[15]=0;
    for(int i=0;i<g->length;i++){v[SNAKE_HEADER+i*2]=g->x[i];v[SNAKE_HEADER+i*2+1]=g->y[i];}return SNAKE_HEADER+g->length*2;
}
int snake_restore(SnakeState *g,const int *v,int count) {
    if(count<SNAKE_HEADER||v[0]!=0x534e4b31||v[1]!=SNAKE_COLS||v[2]!=SNAKE_ROWS||v[3]<2||v[3]>SNAKE_MAX||count!=SNAKE_HEADER+v[3]*2||v[4]<0||v[4]>3||v[5]<0||v[5]>3||v[5]==(v[4]+2)%4||v[6]<0||v[6]>1000000||v[7]<0||v[7]>1||v[8]<0||v[8]>1||v[9]<0||v[9]>1||v[10]==0||v[13]<0)return 0;
    SnakeState next;memset(&next,0,sizeof(next));next.length=v[3];next.direction=v[4];next.pending=v[5];next.score=v[6];next.alive=v[7];next.wrap=v[8];next.grid=v[9];next.random=(uint32_t)v[10];next.food_x=v[11];next.food_y=v[12];next.ticks=v[13];
    for(int i=0;i<next.length;i++){int x=v[SNAKE_HEADER+i*2],y=v[SNAKE_HEADER+i*2+1];if(x<0||x>=SNAKE_COLS||y<0||y>=SNAKE_ROWS||occupied(&next,x,y,i))return 0;next.x[i]=x;next.y[i]=y;}
    if(next.length<SNAKE_MAX&&(next.food_x<0||next.food_x>=SNAKE_COLS||next.food_y<0||next.food_y>=SNAKE_ROWS||occupied(&next,next.food_x,next.food_y,next.length)))return 0;
    *g=next;return 1;
}
