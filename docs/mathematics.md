# The mathematics

Everything here runs on the phone, without internet. Distances are in *page units*: 2.625 units are one density-independent pixel (dp), so a page looks the same on every device.

## Finding an equals sign

A stroke is a list of points $p_1,\dots,p_n$ with chord $d=p_n-p_1$ of length $L=\lVert d\rVert$. Let $u$ be one dp at the current zoom, in page units. The stroke counts as a *bar* when

| Condition | Rules out |
|---|---|
| $L\ge 5u$ | dots |
| $L\ge 0.62\,\max(w,h)$ for its bounding box $w\times h$ | loops and digits that double back |
| path length $\le 1.72\,L+6u$ | wiggles |
| largest distance from the chord $\le\max(0.28\,L,\,4.5u)$ | brackets, `<` and `>` |
| slant $\le 38^\circ$ | upright and diagonal strokes |

Two bars with unit direction $t$, normal $n$ and centres $c_1,c_2$ form an equals sign when

$$
\angle(d_1,d_2)\le 26^\circ,\quad \frac{L_{\min}}{L_{\max}}\ge 0.3,\quad
2.4u\le |(c_2-c_1)\cdot n|\le\max(1.25L_{\max},20u),\quad
|(c_2-c_1)\cdot t|\le\max(0.76L_{\max},10u)
$$

and none of these is true: a stroke crosses the middle of a bar (`+`, `≠`, `±`), a stroke lies between them, an upright stroke meets both of them in their first or last part (`F`, `E`, `[`), or they are far apart or long compared with the writing around them (tables, boxes). Two bars below a line that already has an equals sign are an underline. Two *upright* bars are an equals sign only below a narrow column with a `+` or `×` in it; everywhere else they are digits.

The same test runs again just before anything is sent, because a later stroke can turn two bars into an `F` or a `≠`.

## Checking what the AI says

The model returns what it read and its answer. For an expression without letters the phone evaluates what was read and compares; for an equation it puts each reported root back in. Exact values are compared exactly. A decimal answer may differ by its own rounding, half a unit in its last digit. Trigonometric functions are left alone, because degrees and radians look the same on paper.

## Exact arithmetic

Whole numbers and fractions are pairs of arbitrary-size integers $\tfrac{p}{q}$ in lowest terms with $q>0$, so $\tfrac12+\tfrac13$ is $\tfrac56$. Decimals appear only when an irrational number does, with 10 significant digits.

## Equations

| Kind | Method | Result |
|---|---|---|
| Linear, one unknown | rearranged with fractions | exact |
| Linear system | Gaussian elimination with fractions | exact, or "no solution" / "many solutions" |
| Quadratic | $x=\dfrac{-b\pm\sqrt{b^2-4ac}}{2a}$ with the root in simplest form | exact, including complex roots |
| Polynomial up to degree 12 | rational roots first, then Durand–Kerner for all roots at once and a Newton polish | exact where rational, else 10 digits |
| Anything else in one unknown | sign changes on $[-1000,1000]$, then bisection | real roots in that range |

The last method finds roots where the function changes sign, and drops poles such as $x=0$ in $\tfrac1x$, where the value grows instead of settling. A root where the function only touches zero, or outside the range, can be missed, so the app says which range it searched.

## Calculus

Derivatives follow the usual rules on the expression tree. Integrals are found term by term: powers of $ax+b$, and $\sin,\cos,\tan,\sinh,\cosh,\ln,\exp$ of $ax+b$. For anything harder the app says so instead of guessing.

A definite integral uses adaptive Gauss–Kronrod quadrature with 7 and 15 points,

$$
\int_a^b f\,dx\approx\frac{b-a}{2}\sum_{i=1}^{15}w_i\,f(x_i),\qquad \text{error}\approx|K_{15}-G_7|,
$$

splitting the interval with the largest error until the total falls below $\max(10^{-12},10^{-10}|I|)$. Infinite limits use $x=\dfrac{t}{1-t^2}$, which maps $(-1,1)$ onto the real line. An integral that doesn't settle is reported as not convergent.

## Matrices

Determinant, inverse, rank and products use fractions throughout. Eigenvalues are the roots of the characteristic polynomial, whose coefficients come from the Faddeev–LeVerrier recursion

$$
M_0=0,\quad c_n=1,\qquad M_k=AM_{k-1}+c_{n-k+1}I,\qquad c_{n-k}=-\tfrac1k\operatorname{tr}(AM_k).
$$

## Statistics

| Tool | Notes |
|---|---|
| Summary | sample standard deviation with $n-1$; quartiles by linear interpolation, as in Excel, NumPy and R |
| One mean, before and after | Student's $t$, two-sided, 95% confidence interval |
| Two groups | Welch's $t$ with $\nu=\dfrac{(s_1^2/n_1+s_2^2/n_2)^2}{\frac{(s_1^2/n_1)^2}{n_1-1}+\frac{(s_2^2/n_2)^2}{n_2-1}}$; equal spread is not assumed |
| Three or more groups | one-way ANOVA |
| Line of best fit | least squares, with $r$, $r^2$ and a test of the slope |
| Table of counts | $\chi^2$ test of independence, with a warning when expected counts are below 5 |

Tail areas come from the regularised incomplete beta function (Lentz's continued fraction) and incomplete gamma function. The tests compare them with SciPy.

## Ink

- **Storage.** Coordinates are rounded to 1/16 page unit (0.02 dp) and stored as differences, about 4 bytes per point instead of 60 as text. A CRC-32 checksum detects damage.
- **Smoothing.** Quadratic Bézier curves through the midpoints of neighbouring points: smooth, and never beyond what was drawn.
- **Rubbing out.** The eraser's path is a capsule of radius $r$. A segment is cut where its distance to the path equals $r$, so even a long line with two points is cut exactly under the eraser.
