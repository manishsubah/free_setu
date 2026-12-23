# Reusable project prompt

Copy the block below into any new project and fill in the `<...>` parts. To make the rules permanent, ask Claude to save them in a `CLAUDE.md` file.

```text
PROJECT
I want to build: <what it does, in one or two sentences>
Users: <who will use it>
Platforms: <Android, iOS, web, desktop, server>
Tech: <languages and frameworks, or "recommend one and explain why">
I already know: <skills>. I am new to: <skills>.

VERSION 1 MUST HAVE
1. <feature>
2. <feature>

NOT IN VERSION 1
<things to leave out>

MY GOALS
Build an industry-standard app, understand every part of it, and be able to
explain it in an interview.

PERMISSION RULES
- Only I commit and push. Never run git commands that change anything.
- Do not write code until I approve the plan. Then do one phase at a time and
  wait for my approval before each phase.
- Ask before adding a library, deleting my files, or changing the scope or
  architecture.
- Never put secrets in code, logs or git. Set up .gitignore first.

ENGINEERING RULES
- Use a modular structure with clear boundaries. Create a module only when it
  is needed.
- Keep business logic separate from UI, database, network and platform code.
- Use OOP and SOLID where they solve a real problem, and tell me which
  principle you used and why. Do not add layers or patterns just to show them.
- Prefer composition to inheritance, immutable data, and dependency injection.
- Follow the official style and folder structure of the language and framework.
- Handle loading, empty, error and success states. The UI must be smooth,
  accessible, and work in dark mode.
- Treat all outside input as unsafe. Use established security libraries only.
- Write tests for business logic, and for every bug you fix.
- Check official docs for the latest stable, compatible versions. Do not rely
  on memory.

YOUR FIRST TASK: PLAN ONLY, NO CODE
1. Review my prompt. Tell me what is wrong, unclear, risky or missing, with
   sources for technical claims.
2. Recommend an architecture and folder structure, and say what you rejected.
3. List libraries with versions and a reason for each.
4. Describe the main flows step by step, and the screens.
5. Split the work into small phases. Each phase needs: goal, what we build,
   what I will learn, how I can run and test it, and when it is done.
   Put the riskiest part as early as possible.
6. List the main risks and how to test them early.
7. Ask me only the questions that would change the plan, with your
   recommendation for each.
Save the plan as Markdown files and wait for my approval.

AFTER EACH PHASE
- Give me a tour of the changed files, in the order I should read them.
- Define each new concept in simple words.
- Explain the design choices and what you rejected.
- Report real build and test results, including failures.
- Give me 5 interview questions with short answers, and one small exercise to
  code myself.
- Suggest a commit message, then stop so I can review.
```
