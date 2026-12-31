//! Recognizes drawn lines, circles, rectangles, triangles, and stars.
//!
//! This is the $1 recognizer with the Protractor algorithm, by Jacob O.
//! Wobbrock, Andrew D. Wilson, and Yang Li, as it is in the package
//! `one_dollar_unistroke_recognizer` that the Flutter app uses.

use std::f64::consts::{PI, TAU};
use std::sync::LazyLock;

use crate::freehand::{InputPoint, Taper, Vec2};
use crate::note::{Shape, Stroke};

/// Strokes are compared as this many evenly spaced points.
const POINTS: usize = 64;
/// Strokes are scaled to a square of this size before comparing them.
const SQUARE: f64 = 250.0;
/// Fewer points aren't enough to tell what the shape is.
const MIN_SHAPE_POINTS: usize = 8;
/// A handwritten stroke with fewer points stays as it is. Short strokes are
/// part of a letter.
const MIN_LINE_POINTS: usize = 64;
/// How straight a handwritten stroke has to be, from 0 to 1.
const MIN_LINE_SCORE: f64 = 0.7;
/// A line has to be this many times longer than it's thick.
const MIN_LINE_LENGTH: f64 = 5.0;
/// Lines closer than this to horizontal or vertical become exactly that.
const SNAP_ANGLE: f64 = 5.0 * PI / 180.0;

#[derive(Clone, Copy, Debug, PartialEq)]
enum Kind {
    Circle,
    Rectangle,
    Triangle,
    Star,
}

struct Template {
    kind: Kind,
    outline: Vec<Vec2>,
    forward: Vec<f64>,
    backward: Vec<f64>,
}

static TEMPLATES: LazyLock<Vec<Template>> = LazyLock::new(|| {
    let rectangle = |width: f64| {
        let corners = [(0.0, 0.0), (width, 0.0), (width, 50.0), (0.0, 50.0)];
        corners.map(|(x, y)| Vec2::new(x, y)).to_vec()
    };
    let round = |degrees: f64| {
        let radians = degrees.to_radians();
        Vec2::new(radians.cos(), -radians.sin())
    };
    let shapes = [
        (
            Kind::Circle,
            (0..32)
                .map(|i| round(f64::from(i) * -360.0 / 32.0))
                .collect(),
        ),
        (Kind::Rectangle, rectangle(50.0)),
        (Kind::Rectangle, rectangle(100.0)),
        (
            Kind::Triangle,
            vec![
                Vec2::new(25.0, 0.0),
                Vec2::new(50.0, 50.0),
                Vec2::new(0.0, 50.0),
            ],
        ),
        (
            Kind::Star,
            [90.0, 234.0, 18.0, 162.0, 306.0].map(round).to_vec(),
        ),
    ];
    shapes
        .into_iter()
        .map(|(kind, mut outline)| {
            outline.push(outline[0]);
            let mut points = normalized(&resampled(&outline), false);
            let forward = vectorized(&points);
            points.reverse();
            Template {
                kind,
                outline: normalized(&outline, false),
                forward,
                backward: vectorized(&points),
            }
        })
        .collect()
});

impl Stroke {
    /// Turns a drawn stroke into the shape that it looks like, if any.
    pub fn become_shape(&mut self) {
        let Shape::Freehand(points) = &self.shape else {
            return;
        };
        let points: Vec<_> = points.iter().map(|point| point.position).collect();
        if points.len() < MIN_SHAPE_POINTS || length(&points) == 0.0 {
            return;
        }
        if line_score(&points) >= 0.0 {
            return self.become_line();
        }
        let Some(template) = closest_template(&points) else {
            return;
        };
        let (top_left, bottom_right) = bounds(&points);
        let size = bottom_right - top_left;
        self.shape = match template.kind {
            Kind::Circle => Shape::Circle {
                center: top_left + size * 0.5,
                radius: (size.x + size.y) / 4.0,
            },
            Kind::Rectangle => Shape::Rectangle { top_left, size },
            Kind::Triangle | Kind::Star => Shape::Freehand(
                fitted(&template.outline, &points)
                    .into_iter()
                    .map(|position| InputPoint {
                        position,
                        pressure: None,
                    })
                    .collect(),
            ),
        };
    }

    /// Makes a handwritten stroke straight if it was meant to be a line.
    pub fn straighten(&mut self) {
        let Shape::Freehand(points) = &self.shape else {
            return;
        };
        if points.len() < MIN_LINE_POINTS {
            return;
        }
        let points: Vec<_> = points.iter().map(|point| point.position).collect();
        let min_length = MIN_LINE_LENGTH * self.options.size;
        let is_long = points[0].distance_squared(points[points.len() - 1]) >= min_length.powi(2);
        if is_long && line_score(&points) >= MIN_LINE_SCORE {
            self.become_line();
        }
    }

    fn become_line(&mut self) {
        let Shape::Freehand(points) = &mut self.shape else {
            return;
        };
        let (Some(&first), Some(&last)) = (points.first(), points.last()) else {
            return;
        };
        let pressures = points.iter().map(|point| point.pressure.unwrap_or(0.5));
        let pressure = Some(pressures.sum::<f64>() / points.len() as f64);
        let (start, mut end) = (first.position, last.position);
        let along = end - start;
        let angle = along.y.abs().atan2(along.x.abs());
        if angle < SNAP_ANGLE {
            end.y = start.y;
        } else if angle > PI / 2.0 - SNAP_ANGLE {
            end.x = start.x;
        }
        *points = [start, end, end]
            .map(|position| InputPoint { position, pressure })
            .to_vec();
        self.options.start.taper = Taper::None;
        self.options.end.taper = Taper::None;
    }
}

/// 1 for a perfect line, and less than 0 if it isn't one.
fn line_score(points: &[Vec2]) -> f64 {
    let points = normalized(&resampled(points), true);
    let (start, end) = (points[0], points[points.len() - 1]);
    let along = end - start;
    let line_length = along.x.hypot(along.y);
    if line_length == 0.0 {
        return -1.0;
    }
    let distances = points.iter().map(|point| {
        let offset = *point - start;
        (along.x * offset.y - along.y * offset.x).abs() / line_length
    });
    1.0 - distances.sum::<f64>() / points.len() as f64 / (SQUARE * 0.1)
}

fn closest_template(points: &[Vec2]) -> Option<&'static Template> {
    let vector = vectorized(&normalized(&resampled(points), false));
    TEMPLATES
        .iter()
        .map(|template| {
            let forward = cosine_distance(&template.forward, &vector);
            let backward = cosine_distance(&template.backward, &vector);
            (template, forward.min(backward))
        })
        .min_by(|(_, a), (_, b)| a.total_cmp(b))
        .filter(|(_, distance)| *distance <= 1.0)
        .map(|(template, _)| template)
}

/// The outline of a template where the stroke is, with its size and angle.
fn fitted(outline: &[Vec2], points: &[Vec2]) -> Vec<Vec2> {
    const PRECISION: f64 = 5.0 * PI / 180.0;
    let angle = (indicative_angle(points) / PRECISION).round() * PRECISION;
    let (from, to) = bounds(points);
    let (outline_from, outline_to) = bounds(outline);
    let (size, outline_size) = (to - from, outline_to - outline_from);
    let center = from + size * 0.5;
    let outline_center = outline_from + outline_size * 0.5;
    outline
        .iter()
        .map(|point| {
            let turned = rotated(*point - outline_center, angle);
            Vec2::new(
                turned.x * size.x / outline_size.x,
                turned.y * size.y / outline_size.y,
            ) + center
        })
        .collect()
}

fn length(points: &[Vec2]) -> f64 {
    let lengths = points.windows(2).map(|ends| distance(ends[0], ends[1]));
    lengths.sum()
}

fn distance(a: Vec2, b: Vec2) -> f64 {
    a.distance_squared(b).sqrt()
}

/// Evenly spaced points along the same path.
fn resampled(points: &[Vec2]) -> Vec<Vec2> {
    let interval = length(points) / (POINTS - 1) as f64;
    let last = points[points.len() - 1];
    let mut resampled = vec![points[0]];
    let mut covered = 0.0;
    for ends in points.windows(2) {
        let mut from = ends[0];
        loop {
            let left = distance(from, ends[1]);
            if left == 0.0 || covered + left < interval || resampled.len() == POINTS {
                covered += left;
                break;
            }
            from = from + (ends[1] - from) * ((interval - covered) / left);
            resampled.push(from);
            covered = 0.0;
        }
    }
    // Rounding can leave the last one out
    resampled.resize(POINTS, last);
    resampled
}

fn normalized(points: &[Vec2], keep_aspect_ratio: bool) -> Vec<Vec2> {
    let angle = -indicative_angle(points);
    let center = centroid(points);
    let turned: Vec<_> = points
        .iter()
        .map(|point| rotated(*point - center, angle))
        .collect();
    let (from, to) = bounds(&turned);
    let mut size = to - from;
    if keep_aspect_ratio {
        size = Vec2::new(size.x.max(size.y), size.x.max(size.y));
    }
    let scale = |length: f64| if length == 0.0 { 1.0 } else { SQUARE / length };
    let scaled: Vec<_> = turned
        .iter()
        .map(|point| Vec2::new(point.x * scale(size.x), point.y * scale(size.y)))
        .collect();
    let center = centroid(&scaled);
    scaled.iter().map(|point| *point - center).collect()
}

/// The angle from the first point to the center.
fn indicative_angle(points: &[Vec2]) -> f64 {
    let along = centroid(points) - points[0];
    along.y.atan2(along.x) % TAU
}

fn rotated(point: Vec2, radians: f64) -> Vec2 {
    let (sin, cos) = radians.sin_cos();
    Vec2::new(point.x * cos - point.y * sin, point.x * sin + point.y * cos)
}

fn centroid(points: &[Vec2]) -> Vec2 {
    let sum = points
        .iter()
        .fold(Vec2::new(0.0, 0.0), |sum, point| sum + *point);
    sum * (1.0 / points.len() as f64)
}

/// The top left and bottom right corners.
pub(crate) fn bounds(points: &[Vec2]) -> (Vec2, Vec2) {
    let start = (
        Vec2::new(f64::INFINITY, f64::INFINITY),
        Vec2::new(f64::NEG_INFINITY, f64::NEG_INFINITY),
    );
    points.iter().fold(start, |(from, to), point| {
        (
            Vec2::new(from.x.min(point.x), from.y.min(point.y)),
            Vec2::new(to.x.max(point.x), to.y.max(point.y)),
        )
    })
}

fn vectorized(points: &[Vec2]) -> Vec<f64> {
    let sum: f64 = points
        .iter()
        .map(|point| point.x * point.x + point.y * point.y)
        .sum();
    let magnitude = sum.sqrt();
    points
        .iter()
        .flat_map(|point| [point.x / magnitude, point.y / magnitude])
        .collect()
}

/// The angle between two vectors, once one is turned to be the closest.
fn cosine_distance(a: &[f64], b: &[f64]) -> f64 {
    let (mut dot, mut cross) = (0.0, 0.0);
    for ([ax, ay], [bx, by]) in a.as_chunks().0.iter().zip(b.as_chunks().0) {
        dot += ax * bx + ay * by;
        cross += ax * by - ay * bx;
    }
    dot.hypot(cross).min(1.0).acos()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::note::Pen;

    /// Goes along the corners with a hand that isn't completely steady.
    fn drawn(corners: &[(f64, f64)]) -> Stroke {
        let mut stroke = Stroke::new(Pen::Shape, 0xff00_0000, 5.0);
        for ends in corners.windows(2) {
            for step in 0..30 {
                let t = f64::from(step) / 30.0;
                let wobble = (f64::from(step) * 1.7).sin() * 1.5;
                stroke.add_point(
                    Vec2::new(
                        ends[0].0 + (ends[1].0 - ends[0].0) * t + wobble,
                        ends[0].1 + (ends[1].1 - ends[0].1) * t - wobble,
                    ),
                    None,
                );
            }
        }
        stroke
    }

    fn shape(corners: &[(f64, f64)]) -> Shape {
        let mut stroke = drawn(corners);
        stroke.become_shape();
        stroke.shape
    }

    #[test]
    fn recognizes_a_line() {
        let Shape::Freehand(points) = shape(&[(100.0, 100.0), (500.0, 110.0)]) else {
            panic!("not a line");
        };
        assert_eq!(points.len(), 3);
        assert_eq!(points[0].position.y, points[2].position.y);
    }

    #[test]
    fn recognizes_a_circle() {
        let corners: Vec<_> = (0..=12)
            .map(|i| f64::from(i) * TAU / 12.0)
            .map(|angle| (300.0 + 100.0 * angle.cos(), 300.0 + 100.0 * angle.sin()))
            .collect();
        let Shape::Circle { center, radius } = shape(&corners) else {
            panic!("not a circle");
        };
        assert!(distance(center, Vec2::new(300.0, 300.0)) < 5.0);
        assert!((radius - 100.0).abs() < 5.0);
    }

    #[test]
    fn recognizes_a_rectangle_in_both_directions() {
        let mut corners = [
            (100.0, 100.0),
            (400.0, 100.0),
            (400.0, 250.0),
            (100.0, 250.0),
            (100.0, 100.0),
        ];
        for _ in 0..2 {
            let Shape::Rectangle { top_left, size } = shape(&corners) else {
                panic!("not a rectangle");
            };
            assert!(distance(top_left, Vec2::new(100.0, 100.0)) < 5.0);
            assert!(distance(size, Vec2::new(300.0, 150.0)) < 8.0);
            corners.reverse();
        }
    }

    #[test]
    fn recognizes_a_triangle() {
        let corners = [
            (200.0, 100.0),
            (300.0, 300.0),
            (100.0, 300.0),
            (200.0, 100.0),
        ];
        let Shape::Freehand(points) = shape(&corners) else {
            panic!("not a triangle");
        };
        assert_eq!(points.len(), 4);
        for (point, (x, y)) in points.iter().zip(corners) {
            assert!(
                distance(point.position, Vec2::new(x, y)) < 15.0,
                "{point:?}"
            );
        }
    }

    #[test]
    fn a_dot_stays_a_dot() {
        let mut stroke = Stroke::new(Pen::Shape, 0, 5.0);
        for _ in 0..70 {
            stroke.add_point(Vec2::new(10.0, 10.0), None);
        }
        let before = stroke.clone();
        stroke.become_shape();
        stroke.straighten();
        assert_eq!(stroke, before);
    }

    #[test]
    fn only_long_strokes_are_straightened() {
        let mut short = drawn(&[(0.0, 0.0), (5.0, 0.0), (10.0, 0.0), (15.0, 0.0)]);
        let before = short.clone();
        short.straighten();
        assert_eq!(short, before);

        let mut long = drawn(&[(0.0, 0.0), (100.0, 0.0), (200.0, 0.0), (300.0, 0.0)]);
        long.straighten();
        assert_ne!(long.shape, before.shape);
        let Shape::Freehand(points) = long.shape else {
            panic!("not a line");
        };
        assert_eq!(points.len(), 3);
    }
}
