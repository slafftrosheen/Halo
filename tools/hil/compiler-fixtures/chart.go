package main

import "fmt"

func main() {
	var rate int
	if _, err := fmt.Scan(&rate); err != nil || rate < 0 || rate > 10000 {
		panic("Invalid rate")
	}
	fmt.Println("Day,Sales,Costs")
	for i := 1; i <= 3; i++ {
		fmt.Printf("%d,%d,%d\n", i, rate*i, i)
	}
}
