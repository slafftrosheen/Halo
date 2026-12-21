#include <stdio.h>
int main(void) {
    int rate;
    if (scanf("%d", &rate) != 1 || rate < 0 || rate > 10000) return 1;
    puts("Day,Sales,Costs");
    for (int i = 1; i <= 3; ++i) printf("%d,%d,%d\n", i, rate*i, i);
    return 0;
}
