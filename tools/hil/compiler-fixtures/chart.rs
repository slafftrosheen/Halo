fn main() {
    let mut line = String::new();
    std::io::stdin().read_line(&mut line).unwrap();
    let rate: u32 = line.trim().parse().unwrap();
    assert!(rate <= 10000);
    println!("Day,Sales,Costs");
    for i in 1..=3 {
        println!("{},{},{}", i, rate * i, i);
    }
}
