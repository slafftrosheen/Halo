#include <iostream>
int main() {
    int rate;
    if (!(std::cin >> rate) || rate < 0 || rate > 10000) return 1;
    std::cout << "Day,Sales,Costs\n";
    for (int i = 1; i <= 3; ++i) std::cout << i << ',' << i*rate << ',' << i << '\n';
}
