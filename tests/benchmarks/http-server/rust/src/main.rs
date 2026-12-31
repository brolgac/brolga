//! A small shop: GET /orders/N looks 60 products up, filters and sorts them, and answers with JSON.

use std::{cmp::Reverse, collections::HashMap, env, sync::Arc};

use axum::{
    Json, Router,
    extract::{Path, State},
    response::{IntoResponse, Response},
    routing::get,
};
use serde::Serialize;
use tokio::net::TcpListener;

const PRODUCTS: u32 = 20_000;

struct Product {
    id: u32,
    name: String,
    shelf: String,
    cents: u32,
    stock: u32,
}

type Catalogue = HashMap<u32, Product>;

#[derive(Serialize)]
struct Line<'a> {
    id: u32,
    name: &'a str,
    shelf: &'a str,
    count: u32,
    cents: u64,
}

#[derive(Serialize)]
struct Order<'a> {
    order: i32,
    lines: Vec<Line<'a>>,
    cents: u64,
}

fn catalogue() -> Catalogue {
    (0..PRODUCTS)
        .map(|id| {
            let product = Product {
                id,
                name: format!("Product \"{id}\""),
                shelf: format!("shelf-{}", id % 97),
                cents: 100 + id * 7919 % 9_900,
                stock: id * 31 % 11,
            };
            (id, product)
        })
        .collect()
}

/// The items of one order, which a real shop would read from its database. They are computed from
/// the order's number, so that the shops in Java, Go and Rust answer alike without a database. The
/// numbers come from a linear congruential generator with Knuth's constants for MMIX.
struct Items(u64);

impl Items {
    fn next(&mut self) {
        self.0 = self
            .0
            .wrapping_mul(6_364_136_223_846_793_005)
            .wrapping_add(1_442_695_040_888_963_407);
    }

    fn product(&self) -> u32 {
        (self.0 >> 33) as u32 % PRODUCTS
    }

    /// From 1 to 16.
    fn count(&self) -> u32 {
        (self.0 >> 60) as u32 + 1
    }
}

fn lines(catalogue: &Catalogue, number: i32) -> Vec<Line<'_>> {
    let mut found = Vec::with_capacity(60);
    let mut items = Items(number as u64);
    for _ in 0..60 {
        items.next();
        let product = &catalogue[&items.product()];
        if product.stock == 0 {
            continue;
        }
        let count = items.count();
        found.push(Line {
            id: product.id,
            name: &product.name,
            shelf: &product.shelf,
            count,
            cents: u64::from(count) * u64::from(product.cents),
        });
    }
    found.sort_unstable_by_key(|line| (Reverse(line.cents), line.id));
    found.truncate(20);
    found
}

async fn order(State(catalogue): State<Arc<Catalogue>>, Path(number): Path<i32>) -> Response {
    let lines = lines(&catalogue, number);
    let cents = lines.iter().map(|line| line.cents).sum();
    Json(Order {
        order: number,
        lines,
        cents,
    })
    .into_response()
}

#[tokio::main]
async fn main() -> Result<(), Box<dyn std::error::Error>> {
    let port: u16 = env::args().nth(1).ok_or("a port is missing")?.parse()?;
    let app = Router::new()
        .route("/orders/{number}", get(order))
        .with_state(Arc::new(catalogue()));
    let listener = TcpListener::bind(("127.0.0.1", port)).await?;
    println!("ready");
    axum::serve(listener, app).await?;
    Ok(())
}
