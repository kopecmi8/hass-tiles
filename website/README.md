# The website

[hasstiles.app](https://hasstiles.app/), built with [Astro](https://astro.build/), React and TypeScript. Astro renders the whole page to plain HTML; only the phone at the top runs in the browser.

```
npm ci
npm run dev      # the page at http://localhost:4321, updated as you edit
npm test         # the phone's tests
npm run check    # types and formatting (npm run format fixes the latter)
npm run build    # the finished site in dist/
```

Node.js 22.23.4 or newer is needed.

| Part                                                              | File                                                                 |
| ----------------------------------------------------------------- | -------------------------------------------------------------------- |
| The page's head and the order of its sections                     | `src/pages/index.astro`                                              |
| Texts                                                             | `src/sections/`                                                      |
| Styles of the page                                                | `src/styles/site.css`                                                |
| The phone: what is in the made-up home and what each command does | `src/phone/home.ts`                                                  |
| Icons, colors and state texts of its tiles                        | `src/phone/look.ts`                                                  |
| Its widget, and the sheet with the controls                       | `src/phone/Widget.tsx`, `src/phone/Sheet.tsx`, `src/phone/controls/` |
| What changes by itself until someone touches it                   | `src/phone/useStory.ts`                                              |
| Pictures                                                          | `public/images/site/`                                                |

The phone imitates the app, so change it when the look of the widget, its controls or its taps change.

The page Home Assistant reads at sign-in is not part of this: `npm run build` copies it from [`docs/android`](../docs/android/index.html) as it is.

Merging to `main` puts the site online ([website.yml](../.github/workflows/website.yml)). In the repository's settings, **Pages** → **Source** has to be **GitHub Actions**.
