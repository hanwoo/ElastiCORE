# ElastiCORE Rule Guide

코드 생성 규칙(rule)을 **고르고**, **끄고**, **직접 작성하는** 방법.
**동작:** 표시가 있는 절은 거기서만 동작합니다. **안 됨:** 은 그 밖에서 무엇이 되는지 적습니다 - 빌드 중단, 경고, 또는 생성 안 됨.

DSL로 모델을 쓰는 것이 목적이라면 `elasticore-dsl-guide.md`를,
생성된 코드를 쓰는 것이 목적이라면 `elasticore-dev-guide.md`를 보세요.
이 문서는 **생성되는 코드 자체를 바꾸려는 사람**을 위한 것입니다.

---

## 1. 규칙이란 무엇인가

ElastiCORE 3.0의 생성기는 두 부분으로 나뉩니다.

| | 무엇을 결정하나 | 어디에 있나 |
|---|---|---|
| **규칙(rule)** | *무엇을* 낼지 — 이 필드에 `@Column(length=200)`이 붙는가 | Java 클래스 (`CodeRules`) |
| **스켈레톤(template)** | 그것이 *어디에* 놓이는지 — 파일의 뼈대 | `.tmpl` 파일 |

규칙은 모델을 읽고 판단만 합니다. 문자열을 어떻게 쓰는지 — 세미콜론, import 형태,
프로퍼티 선언 — 는 **언어 이음새(`Syntax`)**가 답합니다. 이 분리가 같은 규칙으로
Java와 Kotlin을 모두 생성할 수 있게 하는 이유입니다.

```
모델(DSL) ──▶ Spec ──▶ 규칙들 ──▶ SourceCode ──▶ 스켈레톤 ──▶ 파일
                                      │
                                   Syntax(언어)
```

---

## 2. 규칙 고르기 (env.yml)

규칙 선택은 도메인의 `env.yml`에서 합니다. **이 설정을 쓰지 않으면 기본 번들이 적용되므로,
대부분의 프로젝트는 이 절을 몰라도 됩니다.**

```yaml
elasticore:
  config:
    publisher:
      rules: [jpa-springboot-v3, kr.co.acme.AcmeRules]
      suppress: [jpa-comment]
```

| 키 | 의미 |
|---|---|
| `rules` | 사용할 규칙 집합. **기본값을 대체**합니다 |
| `suppress` | 끌 규칙의 id. **누적**됩니다 |

값은 세 가지 형태를 모두 받습니다: `[a, b]`, `a, b`, `a`.

### 우선순위

```
env.yml publisher.rules  >  시스템 속성 elasticore.publisher.rules  >  기본 번들
```

### 이름이 가리키는 것

`rules`의 각 이름은 셋 중 하나로 해석됩니다.

1. 등록된 **번들** — 여러 규칙 집합의 묶음
2. 등록된 **규칙 집합** — 하나의 `CodeRules` 클래스
3. **완전한 클래스 이름** — 직접 작성한 `CodeRules` 구현체

### 기본 제공 번들

| 번들 | 무엇을 생성하나 |
|---|---|
| `jpa-springboot` | 2.x 파이프라인과 **같은** 출력 (이력에 적은 2.x 버그 수정 제외 - `elcoreRulesCheck`·`elcoreTreeCheck` 가 비교) |
| `jpa-springboot-v3` | 정리된 출력 — 실제 사용하는 import만, 규칙이 만드는 클래스 애노테이션 |
| `jpa-springboot-kt` | Kotlin 출력 |
| `ddd-springboot` | v3 + 애그리거트 경계 — 루트만 repository/service/controller, 값 객체 불변, 도메인 이벤트 |
| `ddd-springboot-kt` | 위와 같은 읽기의 Kotlin 판 |
| `hexagonal-springboot` | `ddd-springboot` + 인바운드 포트(`<Entity>UseCase`) |
| `hexagonal-springboot-kt` | 위와 같은 육각형의 Kotlin 판 |
| `ts-model` | TypeScript — DTO·enum·검색DTO + 컨트롤러 호출 클라이언트 |
| `mybatis-springboot` | 레이어드 Java 를 MyBatis 로 — `mode: mybatis` 인 도메인이 받음 (JPA 엔티티 껍데기·Repository·Specification 대신 매퍼 인터페이스·XML·스키마; env 가이드 2.3) |
| `ddd-mybatis-springboot` | `ddd-springboot` 를 MyBatis 로 — `architecture = 'ddd'` + `mode: mybatis` 인 도메인이 받음. JPA 가 스스로 하던 일(멤버 cascade·고아 삭제·버전·콜백·도메인 이벤트 발행)은 생성된 저장소 어댑터가 함 (env 가이드 2.3) |
| `hexagonal-mybatis-springboot` | `ddd-mybatis-springboot` + 인바운드 포트 — `architecture = 'hexagonal'` + `mode: mybatis` |
| `mongo-springboot` | 레이어드 Java 를 MongoDB 로 — `mode: mongo` 인 도메인이 받음 (JPA 엔티티 껍데기·Repository·Specification 대신 Spring Data 문서·`MongoRepository`·`Criteria` 검색; env 가이드 2.4). MongoDB 위의 ddd·hexagonal 은 아직 거부 |
| `mongo-springboot-kt` | 같은 것을 Kotlin 으로 — `mode: mongo` 인 Kotlin 도메인이 받음 (저장소의 검색은 companion object; env 가이드 2.4) |

`mode: mybatis` 인 도메인이 env.yml 의 `publisher.rules` 에 `ddd-springboot`·`hexagonal-springboot`·`jpa-springboot-v3` 를
적으면 각각의 MyBatis 번들로 읽습니다 — mode 는 저장 방식을, 번들은 아키텍처를 말합니다.

#### 육각형 번들이 더 만드는 것

`hexagonal-springboot`는 노출된 애그리거트 루트마다 인바운드 포트를 하나
선언합니다.

```
application/port/in/OrderUseCase   <- 애플리케이션이 밖에서 불리는 면
application/OrderService           <- implements OrderUseCase (확장 서비스)
interfaces/rest/OrderController    <- OrderUseCase 를 주입받음 (구현 클래스가 아니라)
```

놓일 자리는 `namespace.inboundPort` 로 정합니다. 선언하지 않으면 `service` 와 같은
패키지에 놓이므로, **기존 프로젝트는 아무 변화도 겪지 않습니다.** 두 방향을 나누고
싶으면 `inboundPort` 를 선언하세요 — 그러면 `port.in` 과 `port.out` 이 나란히 섭니다.

포트의 메서드 목록은 생성된 서비스의 면을 그대로 옮긴 것이라, "서비스가 포트를
구현한다"는 주장을 **컴파일러가 매번 검사**합니다. 아웃바운드 포트는 이미
`port` DSL 이 하던 일입니다 — 어댑터가 런타임 프록시라 생성할 코드가 없을 뿐입니다.

Kotlin 판은 시그니처의 널 허용까지 서비스와 맞춥니다 (`save(dto: OrderDTO): OrderDTO?`).
그 언어에서는 널 허용이 시그니처의 일부라, 맞지 않으면 애초에 컴파일되지 않습니다.

#### 언어별로 다르게 도달하는 규칙

| 규칙 | Java | Kotlin | TS | 비고 |
|---|---|---|---|---|
| `ddd-aggregate` / `ddd-reference` | O | O | - | 경계는 모델의 사실. TS 에서는 엔드포인트가 없다는 형태로 이미 닿아 있음 |
| `ddd-collection` (cascade·orphanRemoval) | O | O | - | ORM 에게 하는 말이라 브라우저에 대응물 없음 |
| `ddd-collection` (add/remove/replace) | O | O | - | Kotlin 프로퍼티를 `MutableList` 로 선언 |
| `ddd-collection` (setter 봉인) | O | O | - | 아래 참고 |
| `ddd-mapper-ref` (쓰기 차단 + 멤버 왕복) | O | O | - | 매퍼는 서버의 것 |
| `ddd-value-object` / `ddd-value-object-kt` | 각자 | 각자 | - | 불변을 Lombok 으로 만드느냐 언어로 만드느냐의 차이 |
| `ddd-event` | O | O | - | 저장 시점에 매여 있음 |
| `ddd-invariant` | O | O | **O** | TS 에서는 강제가 아니라 사전 확인 |
| `ddd-factory` | O | O | - | 애그리거트를 만드는 일은 서버의 것 |
| `ddd-specification` / `ddd-domain-service` | - | - | - | 3.1 에서 제거됨 (`@specification`·`domainService:`·`processManager:` 는 직접 씀); 아직 이 이름을 적은 선택은 이것 없이 실행 |
| `ddd-behavior` | O | O | - | `XxxBase`(재생성) + `Xxx`(개발자 소유) 로 분리 |
| `ddd-command` | O | O | - | `commands:` -> 엔드포인트·명령 DTO·유스케이스·서비스·추상 메서드 |
| `ddd-outbox` | O | O | - | `env.yml` 의 `outbox: true` 일 때 |
| `ddd-state` | O | O | **O** | `states:` -> 명령마다 상태 전이·`canX()`·초기값·`@stamp` 시각. TS 는 `canShip(dto)` |
| `ddd-derive` | O | O | - | `@snapshot`·`@compute` -> `derive(lookup)`, 서비스가 저장 전에 호출 |
| `jpa-service-access` | O | O | - | `@access`·`@owner`·`@password`·`@login` -> CoreService 검사·해시·`authenticate`, `@signin` 이면 `me()`·컨트롤러의 signin·signout·me·유일한 로그인 컬럼 (v3 번들 전부) |
| `jpa-service-state` | O | O | **O** | layered CoreService 의 `states:` 와 `@stamp` (3.1 부터): 이동마다 명령 (`POST /{id}/ship`, 훅 `onShip`), 상태가 허락하지 않는 이동·삭제의 409, 요청에서 읽기 전용인 상태와 stamp. TS 에서는 `canShip(dto)`, `ship(id)`. DDD 번들에서도, `ddd-*`/`hex-*` 세트를 더한 곳에서도 아무것도 쓰지 않음 (layered 번들) |
| `spring-signin-refresh` | O | O | - | `@signin(refresh=request)`·`@signin(refresh=password)` -> 로그인한 행을 요청마다 다시 읽는 필터 `XxxSessionRefresh`, `password` 이면 비밀번호가 바뀌기 전에 열린 세션도 끝남 (v3 번들 전부) |
| `jpa-html` | O | O | - | `html` 필드: CoreService 의 `clean<Field>` / `plain<Field>` 쌍 (jsoup 허용 목록, `@plain` 복사본; 오버라이드 가능) 을 필드를 바꾼 쓰기나 command 뒤에 엔티티에 넘김; 2.x 호환 출력은 빌드 중단 (번들 전부) |
| `jpa-encrypt` | O | O | - | `@encrypt` 필드: JPA 필드에 `@Convert(EncryptConverter)` (MyBatis 는 `EncryptTypeHandler` 로 바인딩), 암호문만큼 긴 컬럼, `@search(eq)` 필드의 블라인드 인덱스를 쓰는 엔티티의 `indexEncrypted()` 를 행을 쓰기 바로 전에 부름 (JPA: 런타임의 `BlindIndexListener`; MyBatis: 루트의 `Lifecycle`, 또는 layered 서비스가 `beforeSave` 뒤); MongoDB 와 2.x 호환 출력은 빌드 중단 (번들 전부) |
| `jpa-value-object-boundary` | O | O | - | `@embeddable` 필드에 DTO 의 검증·JSON 규칙, DTO 쪽 `@Valid` (v3 번들 전부) |
| `ddd-repository-port` / `-adapter` | O | O | - | 브라우저에는 리포지터리가 없음 |
| `hex-usecase` | O | O | - | 두 언어의 스켈레톤이 모두 있음 |

> **Kotlin 에서 setter 를 봉인하는 법.** `private set` 만 쓰면 컴파일이
> 거부합니다 — *"Private setters are not allowed for open properties"*. 엔티티
> 프로퍼티가 `open` 인 것은 all-open 플러그인 때문이고, 그게 없으면 Hibernate 가
> 프록시를 못 만듭니다. 한동안 이건 **ORM 의 요구와 캡슐화가 서로를 배제하는**
> 것으로 기록돼 있었습니다.
>
> 배제하지 않습니다. 플러그인은 **기본값이 final 인 것을 열 뿐, 명시적 `final` 은
> 그대로 둡니다.** 그래서 생성물은 이렇습니다:
>
> ```kotlin
> final var items: MutableList<OrderItem>? = null
>     private set
> ```
>
> 프로퍼티는 봉인되고 클래스는 열린 채로 남습니다 — 양쪽이 실제로 필요로 하던
> 것이 각각 그것이었습니다. Hibernate 는 프로퍼티가 아니라 필드에 쓰므로 영향이
> 없습니다.

여기서 X 인 항목은 조용히 빠지지 않습니다. 언어 전용 규칙은 자기가 쓰는 언어를
말하고(`requireSyntax`), 다른 언어에서 선택되면 그 자리에서 멈춥니다.
"자기 언어에서는 할 일이 없다"고 스스로 판단해 넘어가는 규칙(`ddd-collection`의
메서드 절반)만 아무 말 없이 지나갑니다.

#### 도메인 이벤트 (`ddd-event`)

애그리거트 루트가 `@event(Placed, Cancelled)` 를 선언하면:

```java
OrderPlacedEvent, OrderCancelledEvent   // 루트의 식별자와 발생 시각을 담은 클래스
order.raisePlaced()                     // 루트에 생기는 발생 메서드
```

발생한 이벤트는 그 루트가 **다음에 저장될 때** Spring Data 가 읽어서 발행합니다
(`@DomainEvents` / `@AfterDomainEventPublication`). 저장이 실패하면 발행되지
않고, 발행된 뒤에는 지워지므로 두 번 발행되지 않습니다.

**언제 발생하는지는 생성하지 않습니다.** 주문이 취소될 수 있다는 것은 모델에
있지만 무엇이 취소인지는 없기 때문입니다 — 호출은 개발자가 소유한 확장 서비스에서
합니다.

이벤트 클래스가 놓일 자리는 `namespace.event` 로 정합니다. 선언하지 않으면
엔티티와 같은 패키지에 놓입니다.

#### 불변식 (`ddd-invariant`)

애그리거트가 **항상 참으로 유지하겠다고 약속한 것**입니다. 경계 규칙이 "누가 쓸 수
있는가"를 정한다면, 불변식은 "쓰인 뒤에 무엇이어도 되는가"를 정합니다.

```yaml
Order:
  meta: entity @root @invariant(items.size > 0, 'an order has at least one line')
```

여러 번 쓸 수 있습니다. 각 선언이 별개의 약속입니다.

생성물은 `OrderInvariants` **리스너 클래스**이고 루트의 `@EntityListeners` 에
등록됩니다. 루트의 메서드가 아닌 이유는 JPA 가 클래스당 콜백 하나만 허용하는데
`@genid` 루트는 이미 `@PrePersist` 를 쓰고 있기 때문입니다 — 두 개면 경고가 아니라
**퍼시스턴스 유닛이 아예 뜨지 않습니다.**

검사는 `@PrePersist` / `@PreUpdate` 에서, 즉 **행이 쓰일 때** 실행됩니다. 어떤
경로로 저장하든 지나칠 수 없습니다. 어기면 `IllegalStateException` 입니다 —
사용자 입력을 거절하는 것이 아니라 도메인이 "약속한 적 없는 상태가 되었다"고
말하는 것이므로, 검증 메시지(`@length` 등이 만드는 Bean Validation)와는 다릅니다.

> **멤버가 빠지는 것도 루트의 쓰기입니다.** 마지막 멤버를 지우면 멤버의 행만
> 지워지고 루트의 행은 그대로라, 루트의 리스너만으로는 검사가 실행되지 않습니다.
> 그래서 멤버에 `OrderItemRemovalCheck` 리스너가 붙어, 멤버 행이 지워질 때(flush)
> 루트의 불변식을 남은 상태로 검사합니다. remove 메서드 안에서 검사하지 않는 이유는
> replace 메서드가 전체 교체를 위해 먼저 비우기 때문입니다 — flush 때는 이미 다시
> 채워져 있으므로 교체는 허용됩니다. 루트를 지우는 중이면 검사하지 않습니다.
> 멤버에 루트를 가리키는 필드가 없으면 검사를 만들 수 없어 DSL 경고가 납니다.
> 샘플 테스트: `AggregateInvariantTest` (`emptyingAnOrderIsCaught`,
> `replacingEveryLineIsStillAllowed`, `deletingTheRootIsNotRefused`).

#### 팩토리 (`ddd-factory`)

불변식이 있는 루트는 필드를 하나씩 세팅해서 만들 수 없습니다 — 중간이 유효하지
않기 때문입니다. 유효해지는 순간을 책임질 자리가 팩토리입니다.

```yaml
Order:
  meta: entity @root @invariant(items.size > 0, '...') @factory(place)
```

생성물은 `OrderFactory` 이고 **generate-once 마커**를 답니다. 본문을 쓰기 전에는 시그니처가
모델을 따라가고, 쓴 뒤에는 깔끔하게 합쳐지는 변경만 들어옵니다 - 루트에 필수 필드를 더하면 시그니처가 개발자가 쓴
본문 바로 위라 합쳐지지 않아, 파일을 그대로 두고 손으로 옮기라고 알립니다(`KEPT(yours ...)`,
`elasticore-env-guide.md` 9-2). 본문은 던지는 스텁입니다 — 조용히 무언가
반환하는 스텁은 운영까지 가기 때문입니다.

시그니처는 루트의 필수 필드입니다(생성되는 식별자와 컬렉션은 제외). 모델이 말할
수 있는 최대치이고, 그 다음은 개발자의 파일입니다.

#### 명세 (`ddd-specification`) - 3.1 에서 제거됨

`@specification` 은 3.1 부터 읽지 않습니다(issue 370): 빌드가 선언마다 알림을 출력하고(`DSL_WARN` 이 아님), 3.0 의
`OrderSpecifications` 클래스는 당신의 코드가 쓰는 동안 남으며, `OrderSpecifications.ts` 는 프로젝트에
넘겨집니다. 조건을 직접 쓰세요 - 당신의 static `Predicate<Order>` 메서드로 - 그리고 화면에 필요하면
TypeScript 함수도(`Number(order.totalAmount) > 100`, 아래 참고):

```java
// domain/model/OrderRules.java - 당신의 파일
import java.math.BigDecimal;
import java.util.function.Predicate;

public final class OrderRules {

    private OrderRules() {
    }

    public static Predicate<Order> highValue() {
        return order -> order.getTotalAmount() != null
                && order.getTotalAmount().compareTo(new BigDecimal("100")) > 0;
    }
}
```

boolean 이 아니라 predicate 라서 규칙이 조합됩니다: `highValue().and(hasLines())` 는 규칙으로 만든 규칙입니다.
이미 읽어온 것에서 고르며, 쿼리는 직접 쓰는 Spring Data `Specification<Order>` 입니다.

#### 조건 문법 (`@invariant`)

루트의 약속이 말할 수 있는 것입니다. 직접 이름 붙이는 규칙은 평범한 코드입니다(위의 `@specification`).

| 형태 | 뜻 |
|---|---|
| `items.size > 0` | to-many 의 멤버 수가 그 값보다 큼 |
| `totalAmount > 100` | 숫자가 그 값보다 큼 (`<`, `>=`, `<=`, `==`, `!=` 도 가능) |
| `notes notNull` | 필드가 설정되어 있음 |
| `items notEmpty` | to-many 에 무언가 들어 있음 |

필드·비교·리터럴, 그 이상은 없습니다. 임의 표현식을 받으면 파서를 만들어야 하고,
**거의 맞는 파서는 명백히 제한된 형태보다 나쁩니다** — DSL 이 로직을 넣는 자리처럼
보이기 시작하는데, 그것만은 아닙니다.

> `=` 하나는 **쓸 수 없습니다** - 같음은 `==` 입니다. DSL 애노테이션 파서가 인자 안의 `=` 하나를
> 키/값 목록의 시작으로 읽기 때문입니다(`@invariant`·`@count` 에서는
> `==`·`>=`·`<=`·`!=` 의 `=` 는 비교로 읽습니다). 비슷한 이유로 `:` 도 쓰지
> 않습니다 — meta 줄은 YAML 스칼라라 `이름: ` 을 매핑 시작으로 읽고 파일이 아예
> 로드되지 않습니다.

값은 항상 **접근자로** 읽습니다. 생성되는 리스너가 엔티티 바깥에 있어 필드가 보이지
않고, 지연 로딩 to-many 는 게터로 읽어야 초기화됩니다.

#### 값 객체의 교체 (`ddd-value-object`)

세터를 주지 않는 것은 "값 객체는 바뀌지 않는다"는 말이고, **어떻게 다른 것을
얻는가**에는 답하지 않았습니다. 이제 필드마다 with 메서드가 생깁니다:

```java
Address moved = address.withCity("Rotterdam");   // 원본은 그대로
```

전에는 전체 인자 생성자가 유일한 방법이었는데, 나머지 필드를 호출부에서 위치
순서대로 다시 나열하는 방식이라 둘이 뒤바뀌기 좋았습니다.

#### Kotlin 에서 달라지는 것

규칙이 쓰는 것은 같고, 각 언어가 그것을 말하는 방식만 다릅니다.

| | Java | Kotlin |
|---|---|---|
| 이벤트 클래스 | 필드 + 생성자 + 게터 | 주 생성자의 `val` |
| 팩토리 | `private` 생성자 + `static` | `object` + `fun` |
| 조건식 | `order.getItems()` | `order.items!!` |
| 불변식 리스너 | `@EntityListeners({A.class, B.class})` | `@EntityListeners(A::class, B::class)` — 배열 속성을 vararg 로 받으므로 대괄호를 쓰면 컴파일되지 않습니다 |

#### 엔티티 행위 (`ddd-behavior`) - Generation Gap

엔티티 파일은 DSL 이 바뀔 때마다 다시 생성되므로, 그 안에 쓴 `confirm()` 같은 메서드는
사라집니다. 그래서 행위가 서비스로 빠지고 빈약한 도메인 모델이 됩니다. DDD 번들에서
**루트는 기본으로** 둘로 나뉩니다 (`@behavior` 를 적지 않아도 됩니다).

| 파일 | 성격 | 내용 |
|---|---|---|
| `SalesOrderBase` | 재생성 (`@MappedSuperclass`, abstract) | 필드, 이벤트 발생 메서드, 컬렉션·불변식 배관 |
| `SalesOrder` | **generate-once** (`@Entity`, `extends SalesOrderBase`) | 개발자가 쓰는 업무 메서드 |

```yaml
SalesOrder:
  meta: entity @root @expose(20) @behavior @event(Confirmed)
  fields:
    status: OrderStatus @behavior        # 행위로만 바뀐다
    totalAmount: bigdecimal(14.2) @behavior
```

```java
public class SalesOrder extends SalesOrderBase {
    public void confirm() {
        if (getStatus() != OrderStatus.DRAFT) throw new InvariantViolationException("초안만 확정");
        setStatus(OrderStatus.CONFIRMED);   // protected setter
        raiseConfirmed();
    }
}
```

- **구체 클래스가 엔티티 이름을 그대로 가집니다.** 매퍼·리포지터리·포트·DTO 는 바뀌지 않고
  상위 클래스 하나가 추가될 뿐입니다 (Core Data mogenerator, Apache Cayenne 와 같은 분리).
- **필드 `@behavior`**: setter 가 `protected` (Java: `@Setter(AccessLevel.PROTECTED)`,
  Kotlin: `protected set`), 매퍼가 쓰지 않고, DTO 는 `READ_ONLY` 로 받습니다.
  클라이언트는 상태를 보낼 수 없고 서비스도 직접 바꿀 수 없어, 행위 메서드만이 바꿉니다.
  루트는 적지 않아도 나뉘므로 필드 `@behavior` 만 쓰면 됩니다. 나뉘지 않는 엔티티(`@editable` 루트,
  멤버)의 필드 `@behavior` 는 DSL 경고를 내고 무시합니다.
- **테이블 어노테이션**(`@Entity`, `@Table`, `@DynamicUpdate` …)은 JPA 가 읽는 구체 클래스에
  있습니다. 이 파일은 재생성되지 않으므로 DSL 에서 테이블명·스키마·인덱스를 바꾸면
  생성기가 차이와 새 어노테이션을 출력합니다 - 직접 옮겨 적으세요.
- **기존 프로젝트 전환**: `@behavior` 를 추가하고 생성하면, 생성기가 관리하던 `SalesOrder.java`
  가 얇은 구체 클래스로 바뀌고 필드는 `SalesOrderBase.java` 로 옮겨집니다.
  사용자가 수정한 파일이면 `-Pforce` 없이는 건너뜁니다.
- 적용되지 않는 모양: `@embeddable`, `@abstract`, `@rollup`, 판별자(single table) 계층,
  복합 키. 이들은 JPA 가 상속을 다르게 다루므로 분리하지 않습니다.

##### 루트는 기본으로 잠긴다 (sealed) - `@editable` 로 연다

DDD 번들에서 루트의 필드는 **기본으로 잠깁니다**. 공개 setter 가 없는 모델이 기본이고,
빈약한 모델은 `@editable` 로 **명시적으로 고른** 경우에만 생깁니다.

| 필드 종류 | setter | 요청(POST) | 요청(PUT) | 바꾸는 방법 |
|---|---|---|---|---|
| 기본 (잠김) | `protected` | 받음 | 같은 값이면 통과, 다르면 **422** | 루트의 메서드 |
| `@behavior` | `protected` | 받지 않음 (`READ_ONLY`) | 받지 않음 | 루트의 메서드 |
| `@readonly` / `@noinput` | `protected` (`@editable` 루트는 `public`) | 받지 않음 (`READ_ONLY`) | 받지 않음 | 서버 코드: 새 루트는 `creation()`, 그 뒤는 루트의 메서드 (`@editable` 루트는 `beforeSave` 의 setter) |
| `@editable` | `public` | 받음 | 받음 | setter, PUT |
| id, `@jpa:Version`, 감사 필드 | 그대로 | - | - | 영속성 계층 |

```yaml
SalesOrder:
  meta: entity @root @expose(20) @event(Confirmed)
  fields:
    orderId: string(36) @id @genid
    orderNo: string(20)!          # 만들 때 정하고, 그 뒤로는 메서드로만
    status: OrderStatus @behavior # 요청은 보낼 수도 없다
    memo: string(500) @editable   # 아무 때나 고친다
    lines: List<SalesOrderLine> @OneToMany(mappedBy="order") @editable

Item:                             # 기준정보 - 필드 단위로 고치는 게 맞는 루트
  meta: entity @root @editable @expose(20)
```

- **만드는 길은 `creation()`**: 매퍼는 잠긴 필드를 `to.creation()::setOrderNo` 로 씁니다.
  새 루트에는 무엇이든 받고, 저장되었거나 조회된 루트(`@PostLoad`/`@PostPersist` 로 표시)에는
  **지금 값과 같은 값만** 받습니다. PUT 에 객체 전체를 되돌려 보내는 것은 통과하고, 잠긴 값을
  바꾸려 하면 `InvariantViolationException` - 422 입니다 (`FixedAtCreation`).
  같은 값의 판단: `BigDecimal` 은 `compareTo`(10 과 10.00 은 같다), 참조는 식별자, 값 객체는 구성 요소.
- **코드에서 만들 때**도 같은 길입니다: `order.creation().setOrderNo("SO-1")`
  (Kotlin: `order.creation().orderNo = "SO-1"`). 도메인 쪽이라면 구체 클래스에 팩토리를 두는 편이
  더 좋습니다: `Invoice.issueFor(orderId, orderNo, amount)`.
- **새 루트의 null**: 요청이 값을 보내지 않으면(null) 엔티티의 기본값(`@default`)을 덮어쓰지 않습니다.
  잠긴 필드와 `@behavior` 필드의 DTO 는 기본값을 들고 다니지 않습니다 - 들고 다니면 일부만 보내는
  PUT 이 기본값(예: 합계 0)을 함께 보내 잠긴 값을 바꾸려는 요청이 되기 때문입니다.
  같은 이유로 **`creation().setX(null)` 은 새 루트에서 아무 일도 하지 않습니다** (`if (!settled && value == null) return;`).
  서비스의 `beforeSave` 에서 클라이언트가 보낸 값을 지우는 길이 아닙니다. 요청으로 받지 않을 필드는
  `@readonly`(서버가 정함) 나 `@behavior`(루트의 메서드만 바꿈) 로 선언하면 매퍼가 처음부터 쓰지 않고,
  값을 지우는 일은 루트의 메서드가 `protected` setter 로 합니다.
- **컬렉션**: 루트의 멤버 컬렉션도 잠깁니다 (`creation().replaceLines(...)` 는 새 루트에만).
  초안 편집처럼 요청으로 바꿔야 하면 `@editable` 을 붙입니다.
- **생성 서비스 테스트**(Kotlin - v3 Java 번들은 쓰지 않음)도 `creation()` 으로 픽스처를 만듭니다.
- **2.x·일반 v3 번들에는 영향이 없습니다.** 루트가 기본으로 나뉘는 것은 `ddd-behavior` 가
  선택된 도메인(= `ddd-springboot`, `hexagonal-springboot` 및 Kotlin 번들)뿐입니다.

#### 생성기가 더는 만들지 않는 파일 (elcore3)

DSL 에서 사라진 것이 만들던 파일 - 마지막 `@min` 이 값 타입으로 옮겨 간 루트의 `XxxInvariants`, 이름이
바뀐 명령의 DTO - 는 예전에는 그대로 남아 모양이 바뀐 상위 클래스를 참조하며 빌드를 깨뜨렸습니다.
이제 **모든 도메인을 생성한 실행**의 끝에서, 생성한 디렉터리에 있지만 이번 실행이 만들지 않은 파일 중
다음을 만족하는 것을 지웁니다 (`REMOVED(the DSL no longer produces it)`).

- 첫 줄이 3.0 해시 줄이고, 넘겨준 파일(`Initially generated ...`)이 아니며, 생성기가 쓴 그대로인 파일.
- 수정된 파일은 지우지 않고 경고만 합니다. `-Pdomain=...` 으로 일부 도메인만 생성할 때와
  실패한 산출물이 있을 때는 정리하지 않습니다.

#### 업무 명령 (`ddd-command`)

엔티티의 `commands:` 에 선언한 명령마다 `POST /{id}/<명령>` -> `XxxUseCase` -> `XxxCoreService`
(불러오기·호출·저장) -> `XxxBase` 의 추상 메서드 -> `Xxx` 의 규칙으로 이어지는 한 길을 만듭니다.
DSL 문법과 생성물 표는 `elasticore-dsl-guide.md` 의 "업무 명령" 을 보세요.

- `XxxBase` 에서는 추상 메서드이고, 행위 클래스에는 명령마다 예외를 던지는 틀이 들어갑니다 (Java:
  `throw new UnsupportedOperationException("Xxx.ship: write the rule")`, Kotlin: `TODO("Xxx.ship: write the rule")`).
- 나중에 더한 명령도 틀을 받습니다: 고친 적 없는 행위 클래스는 다시 생성되고, 고친 클래스에는 병합됩니다
  (`MERGED(your edits kept)`). 프로젝트는 빌드되고, 규칙을 쓸 때까지 그 명령을 호출하면 500 입니다 - 컴파일러는 알려 주지 않습니다.
  병합이 닿지 않는 파일(`KEPT(yours ...)`, `SKIP(user-owned)`, `merge = false`)은 틀을 받지 않고, 빠진 메서드를 컴파일러가 알려 줍니다.
- 컨트롤러는 개발자 소유 파일입니다. 손대지 않은 컨트롤러는 다시 생성되어 명령 엔드포인트가
  들어가고, 고친 컨트롤러는 그대로 둡니다.
- `@editable` 필드가 없는 루트는 PUT 을 만들지 않습니다 (컨트롤러와 유스케이스 모두).

#### 생명주기 (`ddd-state`)

엔티티의 `states:` 가 상태 필드와 명령마다의 이동을 선언하면, 명령은 **추상 메서드가 아니라
`XxxBase` 의 구체 메서드**로 생성됩니다. 문법은 `elasticore-dsl-guide.md` 의 "생명주기" 를 보세요.

- 시작 상태가 아닌데 명령이 오면 `InvariantViolationException` - API 는 409 (지금 상태와 충돌): "PurchaseOrder cannot ship when status is CANCELLED; it must be [PLACED]" (필드·엔티티·상태는 라벨로 - "오류 코드와 다국어").
  코드는 `state.PurchaseOrder.status.ship` 이고 요청 언어로 번역할 수 있습니다 (아래 "오류 코드와 다국어").
- 대상 상태와 같은 이름의 이벤트가 `@event` 에 있으면 발행합니다 (`SHIPPED` -> `raiseShipped()`).
- `canShip()` 이 함께 생기고, TypeScript 클라이언트에도 `canShip(dto)` 가 생깁니다 (버튼 표시용).
- 더 할 일이 있으면 행위 클래스에서 override 하고 `super.ship()` 으로 이동시킵니다.
- 상태 필드는 요청으로 쓸 수 없습니다 (`@behavior` 와 같은 취급).
- `states:` 아래 키는 **필드 이름**, 상태 이름은 그 필드 타입인 enum 의 **상수 이름**입니다. enum 에 없는 이름이면
  DSL 경고(`... names SHIPED, which OrderStatus does not have (it has ...)`) 후 생명주기를 생략합니다.
- 나가는 이동이 없는 상태는 끝 상태입니다. `moveXxx` 의 Javadoc 에 시작·이동·끝·도달하지 않는 상태가 정리됩니다.
- 같은 명령이 두 생명주기(두 enum 필드)에 있으면 그 명령은 모든 생명주기의 시작 상태를 먼저 확인(`requireXxx`)한 뒤
  함께 이동합니다. 하나라도 아니면 409 이고 아무 필드도 바뀌지 않습니다. `canX()` 는 조건의 AND.
- layered 에서는(3.1 부터) 모든 layered 번들에 든 `jpa-service-state` 가 같은 생명주기를 **CoreService** 에 씁니다:
  `ship(id)` 는 행을 읽고, 접근을 검사하는 곳이면 `accessWrite(entity, "ship")` 를 부르고, `requireStatus(entity, "ship", ...)` 로 검사하고(같은 409 와
  코드), 이동하고, 시각을 기록하고, 개발자의 `XxxService` 가 재정의할 수 있는 빈 `onShip(entity)` 를 부르고, 저장합니다;
  `checkDeletable(entity)` 가 삭제를 막습니다. 엔티티는 평범한 데이터로 남습니다. `commands:` 가 파라미터를 준 이동은 거기 쓰지
  않습니다 (DSL 경고). `elasticore-dsl-guide.md` 의 "생명주기", 9. 을 보세요.
  순수한 layered 번들에서만 그렇습니다: `ddd-*` 나 `hex-*` 룰 세트를 더한 선택(`rules = ['ddd-state']`, 또는
  `[jpa-springboot-kt, ddd-aggregate, ...]` 같은 조합)은 경고까지 3.1 전과 같은 것을 생성합니다.

#### 파생 값 (`ddd-derive`)

`@snapshot(item.unitCost)` 은 참조한 행의 값을 **한 번** 복사하고(없는 행이면 404),
`@compute(unitCost * quantity)`, `@compute(sum(lines.subTotal))` 는 매번 계산합니다.
엔티티에 `derive(lookup)` 이 생기고 CoreService 가 생성·수정·일괄 수정·조건 수정·명령 뒤 저장 전에
`entity.derive(entityManager::find)` 를 부릅니다. 멤버가 먼저 계산되므로 합계는 최신 줄을 더합니다.
식은 `a * b`, `a + b`, `a - b`(필드나 숫자), `sum(멤버목록.필드)` 만 지원하고, 타입별로
`Money.times/plus`, `BigDecimal.multiply/add`, 정수 연산으로 씁니다. 못 읽는 식은 DSL 경고 후 건너뜁니다.

#### 권한·소유·비밀번호 (`jpa-service-access`)

`@access(read=owner, create=user, ship=admin)`, `@owner(customerId)`, 필드의 `@password`·`@login`·
`@access(admin)` 을 **재생성되는 CoreService** 에서 검사합니다 - 개발자 소유인 컨트롤러가 아니라서,
DSL 을 고치면 다음 빌드에 모든 진입점에 반영됩니다. 어노테이션 표는 `elasticore-annotation-guide.md`
의 "@access / @owner" 를 보세요.

`GET /schema/info` 는 예외입니다: 컨트롤러가 직접 답하므로(DTO 클래스로, 또는 `schemaInfo: model` 이면 모델로, env 가이드 6-6) `@access` 가 적용되지 않습니다.
막으려면 Spring Security 규칙을 두거나(예: `.requestMatchers(HttpMethod.GET, "/api/*/*/schema/info").hasRole("ADMIN")`,
`/api/**/schema/info` 는 Spring 의 경로 패턴이 거부합니다) `@expose(..., schema=false)` 로 끄세요.
`/v3/api-docs` (springdoc) 도 같은 필드 목록을 담으므로 같은 규칙이 필요합니다.

- 템플릿의 슬롯(`${accessCreate}` 등)은 선언이 없으면 비어 있어 생성물이 바뀌지 않습니다.
- 런타임: `io.elasticore.springboot3.security` 의 `CurrentUser`(기본 `SessionCurrentUser`),
  `AccessPolicy`, `PasswordHasher`(기본 PBKDF2), 401·403 예외. 빈을 등록하면 그것을 씁니다.
  `AccessPolicy.level(op)` 은 역할을 적거나 단어를 잇는 항목(`owner|MANAGER`)에는 `null` 을 답합니다(3.0.261123 부터): 그것을
  읽는 직접 쓴 코드는 `null` 을 처리하거나, 모든 항목을 읽는 `require`, `owns`, `ownerFilter` 를 부르세요.
- `@login` + `@password` 엔티티의 CoreService·유스케이스에는 `authenticate` 가 생깁니다. 엔티티 줄에 `@signin` 까지
  있으면 `me()` 와 그 컨트롤러의 `signin`·`signout`·`me` 엔드포인트도 이 규칙이 쓰고, 로그인 컬럼은 unique 가 됩니다
  (unique 는 `@signin` 만으로 - 아래 조건에 걸려 엔드포인트를 만들지 않을 때도).
  조건은 행의 비밀번호를 본인과 관리자만 바꿀 수 있을 것(`update=owner` 와 키를 가리키는 `@owner`, 또는
  `update=admin`·`none`), 요청이 정하는 키면 삭제도 그럴 것(`delete=owner` 와 키의 `@owner`, 또는 `admin`·`none`),
  `@expose`, 키 하나, 그리고 애플리케이션에 `@signin` 하나 - 단일 모듈 프로젝트는 모든 도메인이
  하나의 애플리케이션, 멀티 모듈은 컨트롤러가 생기는 모듈마다입니다. 못 만드는 이유는 엔티티마다 DSL 경고로 나옵니다.
  컨트롤러는 개발자 소유라 손댄 컨트롤러에는 들어가지 않고, 생성 로그가 빠진 엔드포인트도, DSL 이 더는 만들지 않는데
  남아 있는 로그인(`POST /signin`·`GET /me`, 세션에 넣는 역할)도 DSL 경고로 알려 줍니다.
- `@signin(refresh=request)` 이면 `spring-signin-refresh` 가 컨트롤러 옆에 모델과 함께 다시 생성되는 `XxxSessionRefresh` 를 씁니다. 로그인한
  키가 든 세션의 요청마다 먼저 `me()` 로 행을 다시 읽어, 없으면 세션을 끝내고 바뀐 역할은 세션에 넣습니다
  (런타임: `SessionRefreshFilter`, `SessionCurrentUser.refresh`). hexagonal 번들은 컨트롤러처럼 use case 를 주입합니다 (`hex-usecase-refresh`).
  `@signin(refresh=password)` 이면 필터가 `PasswordRefreshFilter` 를 상속하고 `signedInRow()`(CoreService 와 use case)로, 역할과 비밀번호
  해시의 스탬프를 그 한 번의 읽기로 읽습니다. 생성된 수정은 자기가 쓰는 비밀번호를 필터에 알립니다 (`PasswordRefreshFilter.written`).

#### 트랜잭션 Outbox (`ddd-outbox`)

Spring Data 가 발행하는 도메인 이벤트는 **같은 JVM 안**에만 전달됩니다. 거기서 브로커로 보내면
롤백될 트랜잭션의 메시지가 나가거나, 커밋 후 전송 실패로 메시지를 잃습니다. Outbox 는 이벤트를
**같은 트랜잭션**에서 테이블에 적고, 커밋 후 따로 보냅니다.

```yaml
# env.yml
elasticore:
  config:
    outbox: true
```

도메인마다 **infrastructure 패키지**(`namespace.persistence`, 없으면 `repository`)에 생성 — Outbox 는 어댑터이므로
도메인·애플리케이션은 이를 모릅니다(모두 재생성 관리 파일). `@EntityScan` 을 직접 지정하는 앱은 이 패키지를 포함하세요:

| 파일 | 역할 |
|---|---|
| `<Domain>OutboxMessage` | 엔티티 (`<prefix>outbox` 테이블): 애그리거트 종류·ID, 이벤트 타입, JSON, 발생 시각, 발행 시각, 시도 횟수, 마지막 오류 |
| `<Domain>OutboxRepository` | 미발행 100건을 순서대로 잠가서 읽는 조회 |
| `<Domain>OutboxRecorder` | 모든 이벤트를 `BEFORE_COMMIT` 에 JSON 으로 기록 — 변경이 커밋되면 메시지도 있고, 롤백되면 없다 |
| `<Domain>OutboxRelay` | `relay()`: 미발행 메시지를 `OutboxPublisher` 로 보내고 성공 시 발행 처리. 실패하면 그 애그리거트의 뒤 메시지는 멈추고(순서 보장) 다음 번에 재시도. `elasticore.outbox.max-attempts`(기본 10)번 실패한 메시지는 따로 빼 두어 뒤를 막지 않는다. `@Scheduled(fixedDelayString = "${elasticore.outbox.relay-delay-ms:5000}")` — 앱이 `@EnableScheduling` 하면 주기 실행 |

애플리케이션이 쓰는 것은 전송 하나입니다:

```java
@Bean
OutboxPublisher kafka(KafkaTemplate<String, String> kafka) {
    return m -> kafka.send("erp-events", m.getAggregateId(), m.getPayload()).get();
}
```

- 전달은 **최소 한 번**(at least once). 소비자는 `OutboxEnvelope.getId()` 로 중복을 거릅니다.
- `OutboxPublisher` 빈이 없으면 Relay 는 아무것도 하지 않고 메시지는 테이블에 쌓입니다.
- `pending()` 으로 대기 건수를 볼 수 있습니다(모니터링).

#### 프로세스 매니저 (사가) — `processManager:` - 3.1 에서 제거됨

`processManager:` 는 3.1 부터 읽지 않습니다(issue 370): 빌드가 항목마다 알림을 출력하고(`DSL_WARN` 이 아님),
3.0 의 프로세스 매니저와 그 Base 는 당신의 코드가 쓰는 동안 남습니다 - 고친 것은 당신의 것이 되고, 그 Base 가
리스너를 계속 갖습니다. 리스너를 직접 쓰세요 - 아래 두 어노테이션을 단 `@Component` 의 메서드로 - 그리고 그
항목을 지웁니다. 다음 단계가 호출한 쪽의 트랜잭션 안에서(함께 롤백되게) 돌아야 하면, 두 어노테이션 대신
`@EventListener` 하나를 메서드에 붙입니다:

```java
// application/ReceiptingListener.java (billing) - 당신의 파일
import com.acme.billing.domain.repository.ReceiptRepositoryPort;
import com.acme.shop.domain.event.OrderPlacedEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class ReceiptingListener {

    private final ReceiptRepositoryPort receipts;

    public ReceiptingListener(ReceiptRepositoryPort receipts) {
        this.receipts = receipts;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(OrderPlacedEvent event) {
        // 다음 단계는 여기에.
    }
}
```

- 이벤트를 낸 트랜잭션이 **커밋된 뒤, 자기 트랜잭션에서** 실행됩니다. 여기서 실패해도 이미 일어난
  일은 되돌려지지 않습니다 — 재시도·보상은 그 메서드가 정합니다(사가의 보상 단계).
- 이벤트 내용(payload)에 필요한 값을 실어 두면 원래 애그리거트를 다시 읽지 않아도 됩니다.
- 중복 전달에 대비해 멱등하게 작성하세요(예: `findByOrderId` 로 이미 발행했는지 확인).
- 다른 바운디드 컨텍스트의 이벤트는 그 컨텍스트의 다른 클래스처럼 import 합니다. 전달은 같은 애플리케이션 안에서만입니다.
  `elasticore-template-ddd` 의 `billing` 이 그런 예입니다(`ReceiptingListener`, `CrossContextEventTest`).

#### 읽기 모델 — 투영 쿼리

화면·보고서용 조회는 애그리거트가 아니라 **DTO 로 투영**합니다. repository DSL 에서 반환 타입을
DTO 로 적고, JPQL/SQL 의 컬럼 별칭을 DTO 속성 이름에 맞춥니다.

```yaml
repository:
  SalesOrder:
    methods:
      - id: summarizeByPartner
        params: { status: OrderStatus }
        return: List<PartnerSalesDTO>
        query: "SELECT o.partner.partnerId AS partnerId, o.partner.name AS partnerName, COUNT(o) AS orderCount, SUM(o.totalAmount) AS totalAmount FROM SalesOrder o WHERE o.status = :status GROUP BY o.partner.partnerId, o.partner.name"
```

- v3/Kotlin: 리포지터리는 `List<Tuple>` 을 반환하고, 쿼리 포트는 `List<PartnerSalesDTO>` 를 반환합니다.
  어댑터가 `TupleMapper` 로 별칭 → 속성(대소문자·밑줄 무시, 타입 변환 포함)을 채웁니다.
  `List`, `Page`, `Optional`, 단건 모두 지원. 2.x 호환 모드는 기존대로 `List<Object[]>`.
- 별칭이 없는 컬럼은 오류로 알려 줍니다.
- DB 뷰가 이미 있다면 `@immutable(view_name)` 엔티티 + 쿼리 포트로 읽기 모델을 둘 수도 있습니다.

#### 값 객체 (`@embeddable`)

`@embeddable` 은 불변 값 객체(`ddd-value-object`: 세터 없음, `withXxx()` 로 새 값)로 생성되고,
v3/Kotlin 에서는 **DTO 에 그대로 실려** API 로 주고받습니다(요청 JSON 의 중첩 객체). 바뀔 때는
통째로 교체됩니다. 식별자 타입 래핑(`OrderId` 같은 타입 있는 PK)은 지원하지 않습니다 — JPA 가
`@Id` 에 변환기를 허용하지 않아 `@EmbeddedId` 로 모든 계층이 바뀌어야 하기 때문입니다.

#### 다른 애그리거트는 ID 로 참조 (`ddd-reference`)

DDD 번들에서 **다른 루트를 가리키는 to-one 참조**는 ID 필드로 바뀝니다. DSL 은 그대로 씁니다.

```yaml
SalesOrder:
  fields:
    partner: Partner @ManyToOne        # 쓰는 그대로
```

생성 결과:

```java
@Column(name = "partner_partner_id")
@Setter(AccessLevel.PROTECTED)          // 잠김 - 만들 때 정하고, 이후엔 메서드로
private Long partnerId;                 // 참조는 이 필드

/** Another aggregate, to read. The reference is partnerId; ... */
@ManyToOne(fetch = FetchType.LAZY)
@JoinColumn(name = "partner_partner_id", insertable = false, updatable = false)
@Setter(AccessLevel.NONE)
private Partner partner;                // 같은 컬럼의 읽기 전용 조인 - setter 없음
```

- 애그리거트는 다른 루트의 **식별자만** 가지고, 그 객체로 쓸 수 있는 길이 없습니다. 참조를 바꾸는 것은
  `partnerId` 를 바꾸는 것뿐이고, 다른 루트를 고치는 것은 그 루트의 일입니다.
- 관계는 **읽기 전용**으로 남아 조회가 그대로 됩니다: JPQL `o.partner.name`, 파생 쿼리
  `findByPartnerPartnerId`, DTO 의 `partnerName @ref(partner.name)` 표시.
- 컬럼은 관계가 원래 쓰던 이름(`<필드>_<대상 키 컬럼>`, `@db` 가 있으면 그것)이라 **테이블은 바뀌지 않습니다**.
- 필드 이름: 대상 키 이름이 참조 이름으로 시작하면 그 이름(`partner` -> `partnerId`, `item` -> `itemCode`),
  아니면 `참조 + 키`(`category` -> `categoryCatId`). 같은 이름의 필드가 이미 있으면 DSL 경고 후 객체 참조 유지.
- 저장 요청이 보내는 것은 이 ID 필드입니다. 필수 참조(`member: Member!`)이면 DTO 에서 ID 필드가 필수이고,
  응답용 중첩 DTO 는 선택입니다 (3.0.261022-rc1 부터. 이전에는 중첩 DTO 도 `@NotNull` 이라 ID 만 보낸 요청이
  `@Valid` 검증에서 거절되었습니다). `member: Member!`, `book: Book!`(Book 의 키 `isbn`) 의 `LoanDTO`:

  ```java
  @Schema(description = "borrower" , accessMode = Schema.AccessMode.READ_ONLY )
  private MemberDTO member;            // 응답용 - 요청에서는 선택
  ...
  @Schema(description = "memberId" , requiredMode=Schema.RequiredMode.REQUIRED )
  @NotNull
  private Long memberId;               // 저장 요청에 필수

  @Schema(description = "bookIsbn" , requiredMode=Schema.RequiredMode.REQUIRED )
  @NotNull
  @Size(max=13)
  private String bookIsbn;
  ```
- 매퍼는 `@ref(partner.partnerId)` 를 `partnerId` 로 씁니다 (관계 객체는 쓰지 않음).
- 그 키를 선언한 DTO 필드(`@ref(partner.partnerId)`)는 ID 필드입니다: DTO 에는 `partnerId` 가 있고 선언한
  필드는 없습니다. 다른 이름(`partnerKey: long @ref(partner.partnerId)`)이면 DSL 경고 - `partnerKey` 를 보낸
  요청은 읽히지 않으므로, 필드 이름을 `partnerId` 로 하거나 빼십시오.
- 적용 대상: 같은 도메인의, 키가 하나인 다른 루트를 가리키는 to-one (`cascade`, `@embedded`, 역방향
  `@OneToOne(mappedBy)`, 이미 `@joinBy` 를 쓴 필드는 제외). 자기 루트를 가리키는 멤버의 역참조는 그대로.
- 루트가 자기와 같은 종류를 가리키는 참조(루트 `Comment` 의 `parent: Comment`)는 다른 인스턴스, 즉 다른 애그리거트이므로 역시
  id 로 참조합니다: 관계가 쓰던 컬럼의 `parentCommentId` 이고, `@template` 으로 직접 선언한 DTO 에도 남습니다.
- DTO 에 다른 이름으로 선언한 필드(`parentKey: long @ref(parent.commentId)`)는 다른 루트와 마찬가지로 id 필드의 이름으로 나옵니다. `parentKey` 를 보낸 요청은
  무시됩니다. id 필드의 이름을 쓰거나, 선언한 이름을 유지하려면 관계에 `@objectref` 를 적으세요.
- 객체 참조로 두려면 `@objectref`.
- 코드에서: `order.creation().setPartnerId(partner.getPartnerId())` (Kotlin: `order.creation().partnerId = partner.partnerId`).

#### 도메인에서 JPA 걷어내기 (`mapping: xml`) 와 아키텍처 테스트 (`archTest`)

`env.yml` 의 `mapping: xml` 이면 생성기는 도메인 클래스를 평소대로 만든 뒤 JPA 어노테이션을 떼어 내고 같은
내용을 `META-INF/orm.xml` 에 씁니다 (`OrmMapping`). XML 요소 순서는 JPA 3.1 스키마를 따릅니다
(`id`, `basic`, `version`, `many-to-one`, `one-to-many`, `one-to-one`, `many-to-many`, `embedded`, `transient`).
엔티티 리스너(`XxxInvariants`)의 콜백도 XML 로 선언되어, 도메인 패키지에는 `jakarta.persistence` 가 남지 않습니다.
`archTest: true` 는 이것과 헥사고날 경계를 ArchUnit 규칙으로 생성합니다. 자세한 설정은
`elasticore-env-guide.md` 6.1.2, 6.1.3.

한 메서드에 콜백 두 개를 걸지 않습니다: XML 매핑은 메서드 하나에 콜백 하나만 붙이므로, 잠금 표시는
`settleOnLoad()`(`@PostLoad`) 와 `settleOnPersist()`(`@PostPersist`) 두 메서드입니다.

#### 바운디드 컨텍스트 경계

다른 도메인(blueprint)의 엔티티를 직접 참조하면 DDD 번들이 경고합니다. 두 컨텍스트가 같은 테이블
모양을 공유하게 되므로, 상대의 식별자를 컬럼으로 두고 포트(`port:` DSL)로 조회해 이쪽 모델로
변환하는 것을 권장합니다(Anti-Corruption Layer). 생성은 막지 않습니다.

#### 도메인 서비스 (`ddd-domain-service`) - 3.1 에서 제거됨

`domainService:` 는 3.1 부터 읽지 않습니다(issue 370): 빌드가 항목마다 알림을 출력하고(`DSL_WARN` 이 아님),
3.0 의 `PricingDomainService` / `PricingDomainServiceBase` 는 당신의 코드가 쓰는 동안 남습니다. 클래스를
직접 쓰세요 - `domain.service` 패키지의 `@Service` 로, 생성자에서 리포지터리 포트를 받습니다:

```java
// domain/service/PricingService.java - 당신의 파일
import com.acme.shop.domain.repository.OrderRepositoryPort;
import com.acme.shop.domain.repository.ProductRepositoryPort;
import org.springframework.stereotype.Service;

@Service
public class PricingService {

    private final OrderRepositoryPort orders;
    private final ProductRepositoryPort products;

    public PricingService(OrderRepositoryPort orders, ProductRepositoryPort products) {
        this.orders = orders;
        this.products = products;
    }

    // 연산은 여기에.
}
```

`namespace.domainService` 는 그대로입니다: 아키텍처 테스트가 그 패키지를 도메인 코드로 검사합니다. **application
네임스페이스에 두지 마세요** — 도메인 코드라서 유스케이스 옆에 있으면 의존 방향이 뒤집힙니다.

#### TypeScript 에 닿는 것 (`ts-model`)

브라우저가 받는 것은 엔티티가 아니라 DTO 입니다. 그래서 서버의 모든 규칙이 여기
오는 것이 아니라, **브라우저가 정직하게 가질 수 있는 것만** 옵니다.

| 규칙 | TS | 이유 |
|---|---|---|
| `ddd-invariant` | O | 서버가 거절할 것을 미리 물어보는 것 (강제 아님) |
| 애그리거트 경계 | **이미 닿아 있음** | 멤버는 엔드포인트가 없으므로 `ts-api` 가 클라이언트를 만들지 않습니다 |
| `ddd-event` / `ddd-factory` | X | 저장 시점·리포지터리에 매인 것들이라 브라우저에 대응물이 없습니다 |

##### 왜 소수를 `Number(...)` 로 읽는가

생성되는 불변식이 이렇게 비교하고, 화면을 위해 직접 쓰는 규칙도 그래야 합니다(위의 `@specification`).

이 언어에서는 손으로 쓴 사본이 단순 중복이 아니라 **대개 틀립니다.**

```ts
// 손으로 쓰면
order.totalAmount > 100

// 생성되면
Number(order.totalAmount) > 100
```

금액은 TS 에서 `number` 로 선언됩니다 - Jackson 의 기본은 소수를 **JSON 숫자로** 보내고,
`JSON.parse` 는 선언과 무관하게 number 를 줍니다. 그런데 서버가 정밀도 때문에 소수를
**문자열로** 보내도록 설정되어 있으면(`@JsonFormat(shape = STRING)` 등)
첫 줄은 문자열과 숫자를 비교하고, JavaScript 는 금액과 무관하게 false 를 답합니다.
생성된 `Number(...)` 는 두 경우 모두 맞습니다.

같은 이유로 TS 모델은 **서버가 고른 규칙으로** 모양을 정합니다. `ts-model` 번들이 아니라
같은 빌드의 Java/Kotlin 선택이 식별자 참조(`customerId`)·값 객체 인라인(`deliveryAddress`)을
쓰면 TS DTO 도 그렇고, 값 객체마다 인터페이스(`Address.ts`)가 생깁니다. `XxxApi.ts` 는
컨트롤러에 없는 엔드포인트(`@readonly`, `@expose(methods)`, `@restExclude`, 명령만 받는 루트의 `update`)를 만들지
않고, `@writeonly` 필드는 응답에 없으니 optional 입니다. 검색 DTO 의 조건은 모두 optional 이고
`pageNumber`·`pageSize`·`sortColumn`·`sortAscending` 을 가집니다.

컬렉션도 마찬가지로 `.size()` 가 아니라 `.length` 이고, 프로퍼티는 옵셔널이라
모든 읽기 앞에 `!= null` 가드가 붙습니다.

##### 불변식은 강제가 아닙니다

생성된 파일이 그렇게 말합니다. 서버가 행을 쓸 때 거절하는 것이 약속을 참으로
만드는 것이고, 브라우저는 신뢰 대상이 아닙니다. 여기서 얻는 것은 다른 것입니다 —
요청을 보내기 전에 **도메인 자신의 문장으로** 무엇이 잘못됐는지 폼에 말해주는 것.

```ts
violations(order)   // 어긴 약속들. 폼은 한 번에 다 보여주고 싶으므로 목록
isValid(order)      // 하나도 어기지 않았는가
```

#### 포트의 두 방향

헥사고날에는 방향이 둘 있고, 생성물도 둘로 나뉩니다.

| 방향 | 무엇 | 네임스페이스 | 어댑터 |
|---|---|---|---|
| **인바운드** | `OrderUseCase` — 애플리케이션에 들어가는 문 | `inboundPort` (대체: `service`) | 컨트롤러 (생성됨) |
| **아웃바운드 (영속)** | `OrderRepositoryPort` — 도메인이 소유 | `domainRepository` (대체: `entity`) | `OrderRepositoryAdapter` (생성됨) |
| **아웃바운드 (sql/http)** | DSL `port:` 선언 | `port` | **런타임 프록시** (생성물 없음) |

```yaml
namespace:
  inboundPort: com.acme.shop.application.port.in
  port:        com.acme.shop.application.port.out
```

##### sql/http 포트는 애플리케이션의 것입니다

`dbms` / `http` 포트의 계약은 **application DTO** 로 쓰이고, 페이징하면 Spring 의
`Page` 도 씁니다. 그래서 이건 **애플리케이션의 아웃바운드 포트**입니다.

직접 쓰는 도메인 서비스는 그것을 받지 않습니다 — 도메인 코드가 위 계층에 의존하게 되기
때문입니다(아키텍처 테스트가 거절). 도메인은 애그리거트(=리포지터리 포트)를 받고,
sql/http 포트는 그것을 호출하는 서비스가 씁니다.

##### 어댑터는 빈이어야 합니다

생성물은 인터페이스뿐이고 어댑터는 런타임 프록시입니다. 그런데 **아무도 등록하지
않은 프록시는 주입할 수 없는 포트**입니다:

```
No qualifying bean of type 'ShopReportService'
```

Spring Boot 애플리케이션에서는 런타임 라이브러리의 자동 구성이 스캔으로 처리합니다 (3.0.261027-rc2 부터 - 그 전에는
`@EnableElastiCore` 가 있어야 했고, 지금도 붙여 두면 그대로 동작합니다). 찾는 곳은 `@SpringBootApplication` 클래스의
패키지와 그 아래이므로, 그 클래스를 띄우는 `@SpringBootTest` 도 포트 빈을 받습니다. 같은 포트에 직접 선언한
`@Bean` 이 있으면 그것을 씁니다. `DddSampleApp` 은 생성된 코드(`io.elasticore.sample.ddd`)와 다른 패키지(`ddd`)에 있는
테스트 구성이라 스캔이 포트에 닿지 않고, `@Bean` 하나로 직접 등록합니다 — 이음매가 정확히 어디인지 읽기에 가장 좋은
자리이기도 합니다. 자세한 것은 포트 가이드 5장.

#### 리포지터리 포트 (`ddd-repository-port`)

도메인이 소유하는 인터페이스와, Spring Data 를 아는 구현으로 나눕니다.

```java
// domain.repository — Spring 타입이 하나도 없습니다
public interface OrderRepositoryPort {
    Optional<Order> findById(String orderId);
    Order save(Order order);
    void delete(Order order);
    boolean existsById(String orderId);
}

// infrastructure.persistence
@Repository
public class OrderRepositoryAdapter implements OrderRepositoryPort { ... }
```

##### 왜 지금인가

`hexagonal-review` 2-B 는 이걸 "우선순위 낮음"으로 판정했고, 이유는 **"JPA 를 걷어낼
수 있다"는 이득이 실무에서 거의 실현되지 않는다** 였습니다. 그 이유는 지금도 맞습니다.

바뀐 것은 이득이 하나 더 생겼다는 것이고, 그건 이 생성기가 스스로 만든 것입니다 —
도메인 서비스가 도착하면서:

```java
package ...domain.service;
import ...domain.repository.OrderRepository;   // extends JpaRepository
```

**도메인 서비스는 정의상 도메인 코드인데 영속 메커니즘을 주입받고 있었습니다.**
가장 안쪽 계층의 의존이 바깥을 향하는 것 — 이 번들이 이름을 딴 아키텍처가 하지 말라는
바로 그 한 가지입니다. JPA 를 걷어내든 말든 고칠 값이 있습니다.

##### 포트가 좁은 이유

Spring Data 리포지터리를 그대로 흉내 내고 포트라 부르기는 쉽습니다. 그리고 무의미
합니다 — 검색·페이징·명세는 **질의 표면**이고, 그걸 도메인이 소유한 인터페이스 뒤에
두면 `Pageable` 과 `Specification` 이 결국 도메인에 들어옵니다. 의존을 없앤 게 아니라
이름만 바꾼 것입니다.

애그리거트를 넘거나 페이징하는 질의는 **read model 의 일**입니다(17장). 그래서 검색은
도메인 포트가 아니라 **응용 계층의 조회 포트**로 갑니다.

##### 응용 서비스는 포트만 받습니다

이전에는 응용 서비스가 검색을 위해 Spring Data 리포지터리를 직접 썼습니다("응용 계층은
자기 인프라를 알아도 된다"). 그 결과 **모든 응용 서비스가
`infrastructure.persistence` 를 import** 했고, 헥사고날이 금지하는 바로 그 방향이었습니다.
샘플의 계층 테스트가 `.infrastructure.` 를 검사하지 않아 드러나지 않았습니다.

지금은 루트마다 파일이 하나 더 생기고, 응용 서비스는 포트 둘과 `EntityManager`
(매퍼가 식별자를 참조로 바꿀 때만 사용)만 받습니다.

```java
// application.port.out — 응용 계층의 검색 포트. Specification/Pageable 은 여기서만
public interface OrderQueryPort {
    List<Order> findAll(Specification<Order> spec);
    Page<Order> findAll(Specification<Order> spec, Pageable pageable);
    long count(Specification<Order> spec);
    // findAll(), findAll(Sort), findAll(spec, Sort)
}

// application — infrastructure 를 import 하지 않습니다
public class OrderCoreService {
    protected final OrderRepositoryPort repository;   // 찾기·저장·삭제 (도메인 포트)
    protected final OrderQueryPort query;             // 검색·페이징 (조회 포트)
    protected final EntityManager entityManager;      // 참조 해석 전용
}

// infrastructure.persistence — 두 포트를 한 어댑터가 구현
public class OrderRepositoryAdapter implements OrderRepositoryPort, OrderQueryPort { ... }
```

> **기존 3.0 스냅샷으로 만든 헥사고날/DDD 프로젝트:** `OrderService` 는 generate-once 라
> 재생성되지 않습니다. 생성자를 `(OrderRepositoryPort repository, OrderQueryPort query,
> EntityManager entityManager)` 로 바꾸고 `super(repository, query, entityManager)` 를
> 호출하도록 고쳐 주세요. **생성기가 이를 감지해 알려 줍니다** — 소유 파일의 생성자
> 호출이 지금 생성될 것과 다르면 `constructor out of date ... the generator now writes
> super(...)` 경고를 출력합니다.

##### 네임스페이스

| 키 | 무엇 | 대체 |
|---|---|---|
| `domainRepository` | 포트 (도메인) | `entity` |
| `queryPort` | 조회 포트 (응용 계층) | `service` |
| `persistence` | 어댑터 + Spring Data (인프라) | `repository` |

`repository` 를 `.domain.` 아래 두면 도메인이 `JpaRepository` 를 알게 됩니다. 샘플은
`repository` 를 인프라로 옮기고 `domainRepository` 에 포트를 둡니다.

> **복합키 루트는 생성하지 않습니다.** 식별자가 별도 클래스라 어느 클래스인지가
> 아티팩트에 대한 결정인데, 이 룰셋이 조용히 정할 일이 아닙니다.

#### 쓰기 경로가 지키는 것 (v3 서비스 공통)

생성된 코어 서비스(`jpa-springboot-v3`, `ddd-springboot`, `hexagonal-springboot`, Kotlin 판
포함)는 쓰기 전에 다음을 확인합니다. 2.x 호환 번들(`jpa-springboot`)은 바뀌지 않습니다.

| 경우 | 동작 | API 응답 (`spring-api-errors`, 모든 v3 번들에 포함) |
|---|---|---|
| 생성(`save`)에 이미 있는 식별자 | 거절 (`DuplicateKeyException`). 덮어쓰지 않음 | 409 |
| 수정에 보낸 `version` 이 행의 것과 다름 | 거절 (`ObjectOptimisticLockingFailureException`) | 409 |
| 수정이 보낸 값이 제약 위반 (`@Size` 등) | 거절 (`ConstraintViolationException`). 보낸 필드만 검사 | 400 |
| 없는 행 수정 | `EntityNotFoundException` | 404 |
| 요청이 가리킨 행이 없음 - 다른 애그리거트를 id 로 참조 (`loan.memberId`, 주문 줄의 `itemId`) | `InvariantViolationException`, 코드 `reference.<Entity>.<relation>` (DDD 번들, 저장 전 `requireReferences`) | 404 - `Member 99 does not exist` |
| 지금 상태로는 할 수 없는 명령·삭제 (`states:`) | `InvariantViolationException`, 코드 `state.…` | 409 |
| 다른 불변식 위반 | `InvariantViolationException` (`IllegalStateException` 하위) | 422 |
| 손으로 쓴 규칙이 거절 (`beforeSave`, 루트 메서드) | `io.elasticore.springboot3.validation.BadRequestException` (잘못된 요청), `NotFoundException` (가리킨 행이 없음), `ConflictException` (저장된 것과 충돌 - 빌려줄 권수가 없다, 이미 반납했다), `security.ForbiddenException`, `security.NotSignedInException`, `http.PortCallException` (부른 다른 시스템이 실패) | 400, 404, 409, 403, 401, 502 - 던진 메시지가 `detail` 로 나간다. 메시지 코드를 주면 요청 언어로 번역된다 (아래 "손으로 쓴 거절을 번역하기") |
| 조건 삭제 `delete(srchDTO)` | 한 건씩 읽어서 삭제 — 멤버·리스너가 함께 동작 | - |
| 조건 수정 `updateBySpecification` | 한 건씩 읽어서 매퍼로 반영 — 버전·감사·불변식 적용 | - |
| 일괄 수정 `batchUpdate` (`PUT /batch`) | 한 트랜잭션 안에서 행마다 `update(dto)` 를 부름 (3.0.261022-rc1 부터) - 확장 서비스에서 `update()` 를 override 한 규칙이 일괄 수정에도 적용되고, 행마다 같은 검사·`readBack`·409 변환 | 단건 수정과 같음 |

**`@expose(methods="read,search")`** 는 컨트롤러가 제공할 것을 나열합니다(`create`, `read`, `search`, `batchUpdate` 를 포함한
`update`, `deleteBatch` 를 포함한 `delete`, 그리고 적은 곳에만 생기는 `export` - `POST /export`). TypeScript 클라이언트가 따르고 유스케이스는 적지 않은 쓰기를 빼며, 서비스는
모든 메서드를 둡니다. `@restExclude` 를 대체하며, `@restExclude` 는 deprecated 로 아래처럼 계속 적용됩니다(빌드가 쓸 `methods` 목록을 알려 줌).

**`@restExclude(...)`** 는 서비스·컨트롤러·유스케이스·TypeScript 클라이언트에서 메서드를 뺍니다. 이름은 서비스 메서드
(`save`, `update`, `batchUpdate`, `delete`(목록 삭제), `deleteById`, `updateBySpecification`)와 컨트롤러 엔드포인트
(`create`, `read`, `search`, `update`, `batchUpdate`, `deleteBatch`(`POST /delete`), `deleteById`, `schemaInfo`)입니다.
v3 출력에서는 빠진 메서드를 부르는 것도 함께 빠져 컴파일이 깨지지 않습니다: `update` 는 `batchUpdate` 를, `deleteById` 는
`delete`·`deleteBatch` 를, `delete` 는 `deleteBatch` 를, `save` 는 `create` 를 데려갑니다. 헥사고날의 유스케이스
인터페이스도 서비스가 뺀 메서드를 약속하지 않습니다(전에는 `@restExclude(batchUpdate)` 가 `XxxService is not abstract
and does not override abstract method batchUpdate` 로 컴파일되지 않았음). Kotlin 서비스도 Java 처럼 뺍니다(3.0.261120 부터; 그 전에는 남겼음),
`@readonly` 도 마찬가지입니다: 빠진 메서드를 override 하거나 부르는 직접 쓴 Kotlin 코드는 컴파일되지 않으니 그 override 나 호출을 지우세요. 2.x 호환 번들은 적힌 대로만 뺍니다. 프로젝트 규칙이 `ctx(e).excludeMethod("update")` 로
직접 뺄 때도 v3 출력은 같이 데려갑니다(`batchUpdate` 가 없는 `update` 를 부르지 않음). TypeScript 클라이언트는 서버를
따라, 서버가 2.x 호환 출력이면 적힌 것만 뺍니다(`@restExclude(update)` 여도 2.x 서버에 남는 `PUT /batch` 의 `batchUpdate` 는
클라이언트에도 남음). 서버의 모드는 `elcore3ts` 자신의 설정(아키텍처·언어·`output`·`-Pv2`/`-Pv3`·도메인의 규칙)으로
압니다. 아무것도 정하지 않았으면 서버도 기본값인 v3 로 봅니다 - 다만 2.x 가 생성한 소스가 있는 프로젝트이거나, 서버를
마지막으로 만든 `elcore3` 가 `build/elasticore/server.mode` 에 2.x 호환이라고 남겼으면 2.x 서버를 따릅니다.

- **버전 비교**는 DTO 의 `version` 속성을 이름으로 읽습니다(`VersionCheck`). DTO 에 버전이
  없거나 요청이 보내지 않으면 검사하지 않습니다.
- **부분 수정 검증**(`BeanValidation.validatePresent`)은 값이 있는 속성의 제약만 봅니다.
  skip-null 병합은 빠진 필드를 건드리지 않으므로 `@NotNull` 을 요구하지 않습니다.
  `@dynamicupdate(false)` 엔티티는 전체 검증입니다.
- **코어 서비스는 더 이상 `@Service` 빈이 아닙니다.** 확장 서비스만 빈이라 타입당 한
  인스턴스입니다.

DDD 번들의 매퍼는 여기에 더해 **`@jpa:Version` 과 Spring Data 감사 필드
(`@jpa:...CreatedBy/CreatedDate/LastModifiedBy/LastModifiedDate`)를 DTO 에서 엔티티로
쓰지 않습니다.** 응답에는 그대로 나가지만(클라이언트가 버전을 되보내야 하므로), 요청으로
감사 기록을 위조할 수 없습니다.

#### API 오류 응답 (`spring-api-errors`)

`jpa-springboot-v3` 와 `jpa-springboot-kt` 에 포함되어 모든 v3 번들(DDD·헥사고날 포함)이
받습니다. 2.x 호환 번들 `jpa-springboot` 에는 없습니다. 노출된 엔티티가 있는 도메인마다 컨트롤러
패키지에 `ShopApiErrors` (`@RestControllerAdvice`, RFC 9457 `ProblemDetail`) 를 한 번
생성합니다. 위 표의 상태 코드를 답하고, 그 패키지의 컨트롤러에만 적용됩니다.
generate-once 라 응답 형식은 개발자 것입니다. 생성자에서 Spring 이 구성한 Validator 를
`BeanValidation.use(...)` 로 넘겨, 서비스 측 검증도 주입이 필요한 커스텀 제약과
애플리케이션 메시지를 씁니다. 데이터 접근 오류 중에서는 불변식이 실려 오는 두 래퍼(`InvalidDataAccessApiUsageException`,
`TransactionSystemException`)를 잡고, 저장소의 거절은 종류만 말합니다 - `unique`·`referenced`(409), `required`·`check`(400),
`stale`(409) - SQL·인덱스·값을 드러내는 드라이버의 글은 내보내지 않습니다. MongoDB 에서 이미 있는 `@unique` 값도 3.0.261120 부터
`409 unique` 입니다(그 전에는 드라이버의 글). 고친 `XxxApiErrors` 는 깨끗이 병합될 때 이것을 받고, `KEPT(yours ...)` 로 남으면
새로 생성된 것에서 `duplicate(...)` 의 `if (ex.getCause() != null)` 분기를 가져와 넣으세요.

**컨트롤러에 닿기 전의 거절 (`RequestShapeErrors`).** 생성된 `ShopApiErrors` 는 런타임의
`io.elasticore.springboot3.validation.RequestShapeErrors` 를 `@Import` 합니다. Spring MVC 가 컨트롤러 메서드를 부르기
전에 거절한 요청을 **애플리케이션 전체에서** 같은 모양(`ProblemDetail` + `code`)으로 답합니다 - 다른 패키지에 손으로 쓴
컨트롤러도 포함합니다. 전에는 Spring Boot 의 기본 본문 `{timestamp, status, error, path}` 였고 `code` 가 없었습니다.
상태 코드는 전과 같습니다.

| 요청 | 상태 | `code` | 예 (Pet Store 에서 확인) |
|---|---|---|---|
| 본문이 없거나 JSON 이 아님 | 400 | `unreadable` | 본문 `{"lines":` |
| 타입이 받지 않는 값 - 숫자 자리에 글자, 없는 enum 코드, 음수 `quantity`, int 범위 밖 | 400 | `invalid`, `fieldErrors[].code` 는 `typeMismatch` | `lines[0].quantity: a quantity cannot be negative: -1`, `creditCard.creditCardType: Unknown CreditCardType code: DINERS`, `GET /item/abc` -> `itemId: must be a number` |
| 필수 쿼리 파라미터 없음 | 400 | `invalid`, `fieldErrors[].code` 는 `NotNull` | 손으로 쓴 `@RequestParam` |
| 파라미터 제약 (`@RequestParam @Min(1) int page`) | 400 | `invalid`, 제약 이름 (`Min`) | 손으로 쓴 컨트롤러 |
| 손으로 쓴 컨트롤러의 `@Valid` 본문 | 400 | `invalid` | (생성된 컨트롤러의 것은 `ShopApiErrors` 가 답함) |
| 없는 경로 | 404 | `not-found` | `GET /api/petstore/nothing/here` |
| 그 경로에 없는 메서드 | 405 (`Allow` 헤더 그대로) | `method-not-allowed` | `@editable` 이 아닌 루트에 `PUT` |
| 줄 수 없는 응답 형식 (`Accept: image/png`) | 406 | `not-acceptable` | |
| 읽을 수 없는 본문 형식 (`Content-Type: text/plain`) | 415 | `unsupported-media-type` | |

- 브라우저가 페이지를 달라고 하면(`Accept` 에 `text/html`) 404·405 는 Spring Boot 의 오류 페이지(Whitelabel 이나
  `error/404.html`)가 그대로 나옵니다.
- 생성된 컨트롤러의 `findById`·`delete` 가 없는 행에 답하던 **빈 본문의 404** 도 이제 같은 모양입니다
  (`NotFoundException`, `"code": "not-found"`, `"detail": "Item not found"`). `NotFoundException` 은 `@ResponseStatus(404)` 라서
  `spring-api-errors` 를 꺼도 404 입니다 (본문은 Spring Boot 의 것).
- **다르게 답하려면** 그 예외를 `ShopApiErrors` 에서 처리하세요 - 그 파일이 먼저 불립니다. 회사 공통
  `@RestControllerAdvice` 도 `RequestShapeErrors` 가 등록한 처리기(`RequestShapeAdvice`)보다 먼저입니다(그 처리기는 맨 뒤). 확실히 하려면 공통
  advice 에 `@Order` 를 붙이세요.
- **모든 예외에 답하는 공통 advice** (`@ExceptionHandler(Throwable.class)`, `Exception`, `RuntimeException`)에 `@Order` 가 없을 때: Spring 은 advice 빈을
  순서대로 묻고, 맞는 처리기가 있는 첫 advice 가 답합니다. `ShopApiErrors` 는 `@Order(Ordered.LOWEST_PRECEDENCE - 1)` 이라(3.0.261114-rc14 부터) 그런 advice 보다
  먼저이고, 생성된 컨트롤러의 404·409 는 그대로 나갑니다. 그 전에 생성된 `XxxApiErrors` 는 `LOWEST_PRECEDENCE` 로 `@Order` 없는 advice 와 같아
  순서가 정해지지 않고, catch-all 이 500 으로 답할 수 있습니다. `elcore3` 와 `elcoreMigrationCheck` 가 두 파일을 짚어 경고합니다. 그 줄을
  `LOWEST_PRECEDENCE - 1` 로 바꾸거나(고친 적 없는 `XxxApiErrors` 는 그렇게 다시 생성됩니다) 공통 advice 에 `@Order` 를 붙이세요.
- `spring.mvc.problemdetails.enabled=true` 는 켜지 마세요. Spring Boot 의 처리기가 맨 앞(`@Order(0)`)에 서서 필드 검증
  응답(`fieldErrors`)까지 가져갑니다.
- 자동 구성이 아닙니다. `ShopApiErrors` 가 가져올 때만 생기므로, 같은 런타임 라이브러리를 쓰는 2.x 애플리케이션은 그대로입니다.
  `spring-api-errors` 를 끄면 함께 빠집니다. `RequestShapeErrors` 는 처리기(`RequestShapeAdvice`)를 등록만 하는 클래스이고,
  처리기는 `@ComponentScan("io.elasticore.springboot3")` 에 잡히지 않습니다 (예전 포트 가이드가 2.x 앱에 권하던 스캔).
  여러 도메인의 `XxxApiErrors` 가 모두 가져와도 처리기는 하나입니다.
- **이미 있는 `XxxApiErrors` 를 고친 적이 있으면** 다시 생성되지 않으니 클래스에 한 줄을 붙이세요
  (손대지 않았으면 다시 생성되어 붙습니다):
  ```java
  @org.springframework.context.annotation.Import(io.elasticore.springboot3.validation.RequestShapeErrors.class)
  ```
  Kotlin 은 `@org.springframework.context.annotation.Import(io.elasticore.springboot3.validation.RequestShapeErrors::class)`.
- Spring Framework 6.1 (Spring Boot 3.2) 이상이 필요합니다 (`NoResourceFoundException`, `HandlerMethodValidationException`).
  샘플은 Spring Boot 3.3.2 와 4.0.8 에서 확인합니다.
- **다른 시스템 호출 실패 (502)**: 포트를 부른 코드가 실패라고 판단하면 `io.elasticore.springboot3.http.PortCallException` 을
  던집니다. `ShopApiErrors` 가 502, `"code": "upstream"` 으로 답합니다. 언제 무엇을 실패로 볼지는
  `elasticore-dsl-port-guide.md` 2.8 에 있습니다.

#### 오류 코드와 다국어 (Accept-Language)

모든 오류 응답에 프로그램이 분기할 수 있는 `code` 가 있고, 문구는 **한 응답에 한 언어**로 나갑니다:

1. `Accept-Language` 에 적힌 언어를 순서대로 보아, **애플리케이션이 번역한 언어**(classpath 의 `messages_<언어>`, 도메인 번들
   옆 `<도메인>-messages_<언어>`, `ValidationMessages_<언어>` 파일이 있는 언어), 기본 언어, 영어 중 처음 나온 것.
2. 그런 것이 없으면(헤더가 없거나 번역이 없는 언어) **기본 언어**: Spring Boot 의 `spring.web.locale` (Boot 3·4 같은 이름).
   설정하지 않았으면 번들의 기본 문구(영어, 또는 DSL 에 적은 문장)입니다.
3. Bean Validation 의 기본 메시지(`Size`, `NotNull`, `Min` ...)도 같은 언어로, 숫자를 넣어 다시 말합니다
   (`size must be between 0 and 10` / `크기가 0에서 10 사이여야 합니다`). DSL 에 적은 문장은 적은 그대로입니다.

**서버 머신의 언어는 쓰지 않습니다.** 한국어 OS 의 서버도 헤더 없는 요청, `en`, `sv` 에 영어로 답합니다 - Pet Store 를
`-Duser.language=ko -Duser.country=KR` 로 띄워 확인했고, `ShopFlowTest` 가 한국어 JVM 에서 같은 것을 확인합니다.

```yaml
# application.yml - 헤더 없는 요청을 한국어로 (번역 파일 _ko 가 있어야 의미가 있음)
spring:
  web:
    locale: ko
```

- 영어는 번들의 기본 문구라서, `spring.web.locale: ko` 여도 `Accept-Language: en` 이면 영어입니다.
- Hibernate Validator 에 프랑스어가 있어도 애플리케이션이 번역하지 않았으면 `fr` 요청은 기본 언어로 나갑니다 - DSL 문장과
  기본 메시지가 섞이지 않게.
- 세션·쿠키 등 다른 `LocaleResolver` (`spring.web.locale-resolver: fixed` 포함)를 쓰면 그 resolver 가 정한 언어를 따릅니다.
  헤더도 없고 resolver 가 컨테이너의 언어를 그대로 돌려준 요청(아무도 정하지 않은 요청)만 번들의 기본 문구입니다.

번역되는 것:

| 응답 | `title` | `detail` |
|---|---|---|
| 409 (생명주기), 404 (참조한 행 없음), 422 (불변식) | O | O (규칙의 코드로) |
| 409·400 의 데이터베이스 거절 (`stale`, `required`, `unique`, `referenced`, `check`, `conflict`) | O | O (`error.<code>`) |
| 400 필드 검증 (`@Valid`, 서비스 측 검증 모두) | O | 필드 메시지 O (`<제약>.<필드>`, 예 `Size.lines`). 번역이 없는 기본 메시지는 요청 언어로 |
| 컨트롤러 전의 거절 (`RequestShapeErrors`) | O | O (`error.unreadable`, `error.method-not-allowed` ..., 필드는 `typeMismatch.<필드>`) |
| 손으로 쓴 거절에 메시지 코드를 준 것 | O | O (그 코드로) |
| 404·409(이미 있음)·401·403·502·기타 400 중 코드 없이 던진 것 | O | X — 예외 메시지(영어, 식별자 포함) 그대로 |

Pet Store 에서 배송된 주문을 취소하면 (`ShopFlowTest` 로 확인):

```http
POST /api/petstore/purchaseOrder/{id}/cancel
Accept-Language: ko

HTTP/1.1 409
{ "title": "지금 상태에서는 할 수 없는 요청",
  "detail": "주문 상태가 SHIPPED이면 취소할 수 없습니다 (가능한 상태: [PLACED])",
  "code": "state.PurchaseOrder.status.cancel", "status": 409 }
```

3.0.261022-rc1 부터 생명주기 거절은 409, 참조한 행이 없으면 404 입니다 (전에는 생명주기 거절이 422, 없는 행을 id 로
참조한 저장은 외래 키 위반의 409 "Conflicts with stored data", `@snapshot` 이 원본 행을 못 찾을 때만 422). 이미 있는 프로젝트에서는
`<도메인>ApiErrors` 를 **손댄 적이 없으면** 다시 생성되어(`REGENERATED(owned, never edited)`) 새 응답으로 바뀌고 -
422 로 분기하던 클라이언트가 있으면 함께 고칩니다 - **손댄 적이 있으면** 그대로라 생명주기 거절도, 없는 참조도 422 로
답합니다. 그 파일의 `refused(...)` 를 새로 생성된 것처럼 `state.` 는 409, `reference.` 는 404 로 고치세요.

`Accept-Language` 가 없거나 번역이 없는 언어면 (필드는 `@label(en=Order status)` 로, 나머지는 이름으로)
`"detail": "PurchaseOrder cannot cancel when Order status is SHIPPED; it must be [PLACED]"` 입니다.

**코드 체계**

| 코드 | 언제 | 값 (`{0}`, `{1}` ...) |
|---|---|---|
| `not-found`, `already-exists`, `stale`, `required`, `unique`, `referenced`, `check`, `conflict`, `invalid`, `refused`, `state`, `not-signed-in`, `forbidden`, `bad-request`, `no-such-property` | 모든 도메인 공통 (제목 `error.<code>.title`, 문장 `error.<code>`) | - |
| `state.<Entity>.<field>.<command>` | 생명주기: 시작 상태가 아닌데 명령이 옴 (`states:`) | `{0}` 지금 상태, `{1}` 가능한 상태 (코드); 라벨로: `{2}` 필드, `{3}` 엔티티, `{4}` 지금 상태, `{5}` 가능한 상태 |
| `invariant.<Entity>.<field>.min` / `.max` / `.minsize` / `.maxsize` | 필드 범위 불변식 | 라벨로: `{0}` 필드, `{1}` 엔티티 |
| `invariant.<Entity>.<조건>` | `@invariant(조건, '문장')` — 조건식으로 만든 이름 (`items.size > 0` -> `items-size-gt-0`) | 라벨로: `{0}` 조건이 처음 읽는 필드, `{1}` 엔티티 |
| `reference.<Entity>.<relation>` | 요청이 id 로 가리킨 행이 없음 - 다른 애그리거트 참조(저장 전 확인), `@snapshot` 의 원본 (404) | 식별자 |
| `upstream` | 다른 시스템 호출 실패 (`PortCallException`, 502) | - |
| `unreadable`, `method-not-allowed`, `unsupported-media-type`, `not-acceptable` | 컨트롤러 전의 거절 (`RequestShapeErrors`; 제목 `error.<code>.title`, 문장 `error.<code>`) | 405 `{0}` 메서드, 415 `{0}` 본문 형식, 406 `{0}` 낼 수 있는 형식 |
| `error.no-such-path`, `error.missing-value` | 없는 경로(404 `not-found`)의 문장, 없는 파라미터의 필드 메시지 | `{0}` 경로 / - |
| `typeMismatch.<필드>` | 타입이 받지 않는 값의 필드 메시지. `typeMismatch.lines[0].quantity` 그 줄만, `typeMismatch.lines.quantity` 모든 줄. 둘 다 없으면 타입이 거절한 메시지(`Quantity`, enum 의 `fromCode` - 영어), 그것도 없으면 `error.type.number` / `.boolean` / `.text` / `.datetime` / `.enum` / `.other` | `.enum` 의 `{0}` 가능한 값 |
| (손으로 쓴 코드) | 손으로 쓴 거절에 준 메시지 코드 (아래) | 준 값 |

**값에 든 라벨** (`invariant.*` 의 `{0}` `{1}`, `state.*` 의 `{2}`-`{5}`) 은 응답의 한 언어로 나갑니다:

- 영어(번들의 기본 문구): `@label(en=...)`, 없으면 필드·엔티티 이름 - `--` 문구는 쓰지 않습니다.
- 다른 언어, 예를 들어 `ko`: `@label(ko=...)`; 없으면 도메인의 `env.yml` 에 `config: labelLanguage: ko` 가 있을 때 `--` 라벨
  (`elasticore-env-guide.md`); 그것도 아니면 이름.
- 상태: enumeration 의 `<라벨 컬럼>_ko` 컬럼(`label_ko`, `elasticore-dsl-guide.md`), `labelLanguage` 에서는 라벨 컬럼 그 자체,
  없으면 `{0}` 이 말하는 코드(`SHIPPED`); 가능한 상태는 `{1}` 의 틀을 그대로 씁니다(`[PLACED, SHIPPED]`).
- 메시지 번들 옆의 라벨 번들(`i18n/<domain>-labels_<언어>.properties`, 생성)에서 읽습니다. 생성된 거절은 이것을
  `io.elasticore.springboot3.validation.Label` 값으로 넘깁니다 - 이 거절이 쓰이는 곳 어디서나: ddd·hexagonal 번들, JPA 와 MyBatis, Java 와 Kotlin.
- 기본 문구는 이 값으로 부릅니다 (`invariant.Account.annualRevenue.min={0} must be at least 0`,
  `state.PurchaseOrder.status.cancel={3} cannot cancel when {2} is {4}; it must be {5}`). DSL 에 적은 문장
  (`@min(0.01, 'price must be positive')`) 은 적은 그대로이고, 번역은 값을 써도 되고 안 써도 됩니다.
- 전에 쓴 번역은 뜻이 그대로입니다: `state.*` 의 `{0}` 과 `{1}` 은 여전히 코드이고, 라벨이 없는 모델은 영어로
  전과 글자 하나 다르지 않게 답합니다(`... it must be [PLACED]`). 예외의
  `getMessage()` (로그) 는 전처럼 이름이 든 영어 문장입니다.

**번역하는 법**

1. 빌드하면 도메인마다 `src/main/resources/i18n/<도메인>-messages.properties` 가 생깁니다.
   그 도메인이 답할 수 있는 **모든 코드와 기본 문구**가 들어 있습니다 (생성물: 고치지 마세요).
2. 같은 폴더에 `<도메인>-messages_ko.properties` 를 만들어 필요한 키만 번역합니다
   (UTF-8 로 저장해도 됩니다). 빠진 키는 기본 문구로 나갑니다.

```properties
# src/main/resources/i18n/petstore-messages_ko.properties
error.state.title=지금 상태에서는 할 수 없는 요청
state.PurchaseOrder.status.cancel=주문 상태가 {0}이면 취소할 수 없습니다 (가능한 상태: {1})
state.PurchaseOrder.status.delete={2}이(가) {4}인 {3}은(는) 지울 수 없습니다 (지울 수 있는 상태: {5})
invariant.PurchaseOrder.lines.minsize=장바구니가 비어 있습니다
Size.lines=장바구니가 비어 있습니다
NotNull.lines=장바구니가 비어 있습니다

# 컨트롤러 전의 거절 - RequestShapeErrors 도 모든 도메인 번들과 그 옆 번역을 읽습니다
error.unreadable=요청 본문이 없거나 JSON 이 아닙니다.
error.method-not-allowed={0} 메서드는 여기서 쓸 수 없습니다.
typeMismatch.lines.quantity=수량은 0 이상의 정수입니다
```

- 필드의 값은 Spring 의 순서입니다: `{0}` 필드, 그다음 제약 속성의 이름순 (`Size` 는 `{1}` max, `{2}` min).
  `Size.login=로그인은 {1}자까지` 는 `@Valid` 와 서비스 측 검증 모두에 같은 값으로 나갑니다.
- **필드 없는 코드(`Size=`, `NotNull=`)는 쓰지 마세요.** 그 언어의 모든 `@Size` DSL 문장을 덮어 버리고, 범위는 위치
  (`{1}`, `{2}`)로만 받습니다. 필드마다(`Size.login`) 쓰거나, 쓰지 않으면 기본 메시지가 요청 언어로 숫자와 함께 나갑니다.
- **`ValidationMessages*.properties` 로 언어를 맞추지 마세요.** 기본 파일(`ValidationMessages.properties`)은 다른 모든
  언어의 Hibernate Validator 번역을 덮고, `_<언어>` 파일만 두면 그 파일이 없는 언어의 요청에 서버 머신의 언어로 답하게
  됩니다(JDK 의 bundle fallback). 위의 규칙이 이미 한 응답을 한 언어로 맞춥니다.

찾는 순서: classpath 의 `messages_<언어>.properties` -> 도메인 번들과 그 옆 번역 ->
애플리케이션의 `MessageSource` (예: `spring.messages.basename` 으로 바꾼 번들) -> 기본 문구. 설정은 필요 없습니다.
앞의 둘은 **요청 언어의 파일을 먼저** 봅니다: `messages_ko`, 모든 도메인의 `_ko` 파일을 다 본 뒤에야 기본 파일(영어)을 봅니다.
그래서 도메인이 여럿이어도(`billing`, `shop`) `shop-messages_ko` 에만 둔 `error.unreadable` 번역이, 이름순으로 앞선
`billing-messages.properties` 의 영어에 가려지지 않습니다.
다만 `spring.messages.basename` 을 바꿔 둔 번역은 도메인 번들(영어 기본 문구)보다 뒤에 찾으므로, 도메인 코드의
번역은 `messages_<언어>.properties` 나 도메인 번들 옆 파일에 두세요.

- **작은따옴표**: 값이 들어가는 문장(`state.*`, `reference.*`, 값을 준 손으로 쓴 코드)은 자리가 있든 없든 Java
  `MessageFormat` 규칙을 따라 `'` 를 `''` 로 적습니다 (`can''t`). `invariant.*` 문장은 `{` 가 있을 때만 값을 받습니다:
  자리가 없는 문장은 값이 생기기 전처럼 적은 그대로 나가고 (`can't`), `{0}` 이 있는 문장은 `''` 로 적습니다.
- 같은 엔티티의 두 `@invariant` 가 같은 이름이 되면 두 번째에 `-2` 가 붙습니다. 조건식의 `+ - * /` 와 한글 등은
  이름에 구분되어 들어갑니다 (`a + b > 0` -> `a-plus-b-gt-0`).

**손으로 쓴 거절을 번역하기**

`beforeSave`·루트 메서드·서비스 오버라이드·포트를 부르는 코드에서 던지는 런타임의 예외는 **메시지 코드**를 받습니다.
생성된 거절과 같은 순서로 번역을 찾고, 없으면 두 번째 인자(기본 문구, 값이 있으면 `MessageFormat` 패턴)가 나가며,
응답의 `code` 가 그 코드가 됩니다:

```java
throw new ConflictException("loan.no-copy-left", "No copy of {0} is left to lend", isbn);
```

```properties
# src/main/resources/i18n/library-messages_ko.properties (도메인 번들 옆, 개발자 파일) 또는 messages_ko.properties
loan.no-copy-left=빌려줄 수 있는 {0} 이(가) 없습니다
```

```http
HTTP/1.1 409                       (Accept-Language: ko)
{ "title": "...", "detail": "빌려줄 수 있는 978-0-00 이(가) 없습니다", "code": "loan.no-copy-left", "status": 409 }

HTTP/1.1 409                       (헤더 없음)
{ "title": "Conflicts with stored data", "detail": "No copy of 978-0-00 is left to lend", "code": "loan.no-copy-left", "status": 409 }
```

| 예외 (`io.elasticore.springboot3.`) | 상태 | 코드 없이 던지면 `code` |
|---|---|---|
| `validation.BadRequestException(code, message, args...)` | 400 | `bad-request` |
| `security.NotSignedInException(code, message, args...)` | 401 | `not-signed-in` |
| `security.ForbiddenException(code, message, args...)` | 403 | `forbidden` |
| `validation.NotFoundException(code, message, args...)` | 404 | `not-found` |
| `validation.ConflictException(code, message, args...)` | 409 | `conflict` |
| `http.PortCallException(code, message, args...)` | 502 | `upstream` |

- 기본 문구는 코드에 적습니다. 생성되는 `<도메인>-messages.properties` 는 손으로 쓴 코드를 모르고 빌드마다 다시 쓰이므로
  거기에 적지 마세요. 번역만 그 옆 `_ko` 파일이나 `messages_ko.properties` 에 둡니다.
- 값이 있는 문장은 `'` 를 `''` 로 적습니다 (기본 문구도). 예외의 `getMessage()` 는 값을 넣은 기본 문구입니다(로그에 그대로).
- 코드 없이 던지면(`new ConflictException("...")`) 예전처럼 그 메시지 그대로 나가고 `code` 는 표의 마지막 칸입니다.
- 불변식처럼 상태를 코드로 고르는 거절은 `InvariantViolationException(code, message, args...)` 입니다 (`state.` 409,
  `reference.` 404, 그 밖 422). 생성된 코드를 손으로 던지면서 그 문장이 부르는 것보다 값을 적게 주면 (`state.*` 에
  코드 둘만), 응답은 준 메시지입니다 - `{3}` 이 남은 문장은 나가지 않습니다.
  기본 문장의 `{0}`, `{1}` ... 은 표의 예외들처럼 값으로 채웁니다(3.0.261125 부터; 그 전에는 `{0}` 이 남았음).
  자리표시가 없는 문장은 따옴표까지 적은 그대로 둡니다.
- 확인: Pet Store `ShopFlowTest.aRefusalHandCodeThrowsIsSaidByItsCode` (테스트용 컨트롤러가 던진 것).
- 고친 적이 있는 `XxxApiErrors` 는 다시 생성되지 않아 처리기가 `ex.getMessage()` 만 씁니다. 새로 생성된 파일처럼
  `coded(problem(..., messages.text(ex.getCode(), ex.getMessage(), ex.getArgs())), ex.getCode())` 로 고치세요.

**400 (필드 검증)** 은 `errors` (`"필드: 메시지"` 목록, 예전과 같음) 에 더해 `fieldErrors` 를 보냅니다:
`[{ "field": "keyword", "code": "Size", "message": "검색어은(는) 50자까지입니다", "values": { "max": 50 } }]`. 필드 메시지는 Spring 의
메시지 코드(`Size.keyword`, `NotNull.customerDTO.login`, `NotNull` ...)로 같은 번들에서 찾습니다.
`values` (3.1 부터) 는 제약이 선언한 값을 속성 이름으로 담습니다 - `validateXxxCodes` 가 부르는 이름: 숫자(`DecimalMin` 의 경계도)와 문자열,
기본값 그대로인 속성(`Size` 의 `min` 0)과 `inclusive` 는 빼고, 없으면 `{}` (`NotNull`, `typeMismatch`, 직접 만든 제약).
`{0}` 을 쓰는 메시지(`Size.keyword={0}은(는) {1}자까지입니다`)는 필드를 응답 언어의 라벨로 부릅니다
(라벨 번들의 `ProductSrchDTO.keyword`: `@label(en=...)`, "--" 문구). 라벨이 없으면 예전처럼 속성 이름입니다.
중첩 경로(`lines[0].quantity`)는 요소 타입의 라벨(`OrderLineDTO.quantity`)이고, 애플리케이션이 메시지에 필드 이름을 적었다면
(`keyword=...`, Spring 방식) 그 이름을 둡니다. `field` 와 `detail`/`errors` 의 앞부분은 속성 경로 그대로입니다. 라벨은 필드의
제약 오류에만 붙습니다: `typeMismatch` 나 `@RequestParam` 은 이름 그대로입니다.
생성된 TypeScript 클라이언트의 `ApiError` 는 `code`, `fieldErrors` (필드 -> 메시지), `fieldValues` (필드 -> 값)를 읽습니다.
`validateXxx` (필드 -> 메시지, 그대로) 옆의 `validateXxxCodes(value, partial)` 는 보내기 전에 같은 검사를 하고
`fieldErrors` 가 부르는 이름으로 답합니다: `[{ field: "name", code: "Size", values: { max: 30 } }]` - `NotNull`, `Size`
(`min`, `max`), `Min`/`Max` (`value`, 소수형이나 소수 값이면 `DecimalMin`/`DecimalMax`), `Pattern` (`regexp`), `Email`.
다른 언어의 화면은 코드와 값으로 자기 말로 씁니다.
본문 없는 2xx - 204, 또는 `PUT /batch` 의 200(`ResponseEntity.ok().build()`) - 는 클라이언트에서 `undefined`(조회는 `null`)이고, JSON 파싱 오류가 아닙니다.

- 런타임: `io.elasticore.springboot3.validation.ErrorMessages` (`text`, 서비스 측 검증의 `violation`),
  `RequestShapeErrors`, `InvariantViolationException(code, message, args...)`.
- 이미 있는 `XxxApiErrors` 는 개발자 파일(generate-once)입니다. 한 번도 고치지 않았다면 다시 생성되고,
  고쳤다면 그대로 둡니다. 새 형식을 쓰려면 파일을 지우고 다시 빌드하세요. 고친 파일도 런타임만 올리면 `@Valid` 의
  기본 메시지는 요청 언어로 나갑니다(`messages.text(f)`). 서비스 측 검증은 `messages.text(code + "." + field, v.getMessage())`
  를 `messages.violation(code + "." + field, v, v.getMessage())` 로 바꿔야 같아집니다.
- 이미 있는(고친) `XxxApiErrors` 에서 `values` 를 쓰려면 파일의 `fieldError(field, code, message)` 대신 런타임으로 항목을 만드세요 -
  `invalidBody` 에서 `Map<String, Object> entry = messages.fieldError(f);`, `invalid` 에서 `messages.fieldError(v)` (Kotlin:
  `ex.bindingResult.fieldErrors.map { messages.fieldError(it) }`, `ex.constraintViolations.map { messages.fieldError(it) }`). `{0}` 의 라벨은 고칠 것이 없습니다.
- `MessageSource` 빈이 여럿이고 primary 가 없으면 애플리케이션의 것은 쓰지 않습니다 (기동은 됨). classpath 의
  `messages_<언어>.properties` 와 도메인 번들은 그대로 찾습니다.
- 번역이 있는지는 classpath 의 파일(`messages_<언어>`, 도메인 번들, `ValidationMessages`)로 봅니다. `spring.messages.basename`
  으로 바꾼 번들에만 있는 언어는 번역으로 보지 않습니다 - 그 언어도 쓰려면 위 파일 중 하나를 두세요.
- 생성기와 **런타임 라이브러리(`elasticore-springboot3`/`4`)를 같은 버전으로** 올리세요. 생성된 엔티티가 런타임의
  `InvariantViolationException(code, message, args...)` 와 `ErrorMessages` 를, 생성된 `XxxApiErrors` 가 `RequestShapeErrors`
  를 씁니다 (예전 런타임에는 없어서 컴파일되지 않음).

#### Kotlin 에서 생성물이 부팅되기 위한 것

Kotlin 샘플을 Spring Boot 로 실제 기동하며(`ShopApiContractTest`) 드러난 세 가지를 고쳤습니다.
`kotlin-spring` 플러그인이 없어도 동작합니다.

- 확장 서비스(`OrderService`)는 `@Transactional` 을 상속하므로 `open class` 입니다.
- 리포지터리 어댑터는 `@Repository` 예외 변환 프록시 대상이라 `open class` 입니다.
- 엔티티 컬렉션은 `MutableList<X>` 입니다. `List<X>` 는 열린 엔티티 타입에 대해
  `List<? extends X>` 로 컴파일되어 Hibernate 가 raw 컬렉션으로 거절합니다.

Spring 을 쓰는 Kotlin 앱은 `org.jetbrains.kotlin:kotlin-reflect` 가 필요합니다.

#### 애그리거트 멤버 — 쓰기는 루트로만

- **컬렉션 멤버**의 게터는 읽기 전용 뷰를 돌려줍니다 — Java 는
  `Collections.unmodifiableList`, Kotlin 은 프로퍼티 getter 가 `MemberList.view(field)`.
  `order.getItems().add(x)` 는 `UnsupportedOperationException` — 전에는 소유자가 설정되지
  않은 채 저장 시 조용히 사라졌습니다. 추가·삭제는 `addOrderItem` / `removeOrderItem` /
  `replaceItems` 로.
- **멤버 삭제도 루트의 쓰기입니다.** 불변식을 선언한 루트의 멤버에는
  `OrderItemRemovalCheck` 리스너가 붙어, 멤버 행이 삭제될 때(flush) 루트의 불변식을
  남은 상태로 검사합니다. 마지막 주문 상품을 지우는 것이 이제 거절됩니다. 교체
  (`replaceItems`)는 flush 시점에 이미 채워져 있으므로 허용됩니다. 이를 위해
  `removeX()` 는 멤버의 루트 참조를 비우지 않습니다(행은 같은 flush 에 삭제).
- **1:1 멤버**(`@OneToOne` + 같은 애그리거트)는 루트 DTO 로 오가며, 수정 시 기존 멤버를
  **제자리에서 갱신**합니다(새 행으로 바꾸지 않음). 멤버는 자기 엔드포인트가 없으므로
  루트 DTO 에서 `--` 로 빼면 도달할 길이 없습니다.
- **도메인 이벤트**의 `occurredOn` 은 `raiseX()` 를 부른 시각입니다. 이벤트 객체는
  식별자가 생긴 뒤(발행 시)에 만들어지지만 시각은 raise 때 고정됩니다.

### 잘못 조합하면 실패합니다

파일 셸은 정의상 언어 전용입니다. 번들은 이름의 목록일 뿐이라 잘못 조합해도
**아무도 눈치채지 못합니다** — 템플릿은 텍스트고, `.kt` 파일 속 Java는 컴파일러가
돌 때에야 드러납니다.

그래서 셸은 자기가 쓰는 언어를 말합니다:

```java
c.requireSyntax(Syntax.KOTLIN, "kt-dto-file");
```

어긋나면 어느 규칙이 어느 언어를 쓰려 했는지와 함께 그 자리에서 멈춥니다.
Kotlin 빌드에서 도메인이 Java 번들이나 Java 전용 세트(`jpa-springboot-v3`, `ddd-springboot`, `ddd-value-object` ...)를 적으면 파일을 하나도 쓰기 전에 멈추고,
대신 적을 Kotlin 이름(`jpa-springboot-kt`, `ddd-springboot-kt`, `ddd-value-object-kt`)을 알려 줍니다 - 또는 `publisher.rules` 를 빼세요.

### 언어별 규칙 선택

`publisher.rules`는 **서버의 규칙**을 정합니다. Java와 Kotlin은 둘 다 서버라
같은 키를 씁니다. TypeScript는 산출물이 다른 프로그램이라 **자기 키**를 씁니다.

| 키 | 적용 대상 |
|---|---|
| `publisher.rules` | Java, Kotlin |
| `publisher.rules.kt` | Kotlin (Kotlin 빌드의 `elcore3`) |
| `publisher.rules.ts` | TypeScript (`elcore3ts`), Java 빌드와 Kotlin 빌드 모두 |

`publisher.rules`에 Kotlin 번들을 적어두면 TypeScript 생성이 그걸 물려받아
`.ts` 파일에 Kotlin 규칙이 들어갑니다 — 그래서 TypeScript는 물려받지 않습니다.

`publisher.rules.kt` 와 `publisher.rules.ts` 는 `rules` **아래**의 키입니다: `rules` 가 목록이 아니라 맵이 되므로,
그 옆에 서버의 목록을 함께 둘 수 없습니다. Kotlin 서버의 목록은 `kt:` 아래에 씁니다:

```yaml
    publisher:
      rules:
        kt: [jpa-springboot-kt, ddd-aggregate]   # elcore3 (Kotlin)
        ts: [ts-model]                           # elcore3ts
```

맵에서 자기 키를 찾지 못한 실행은 `publisher.rules` 를 적지 않은 것처럼 실행됩니다: 그 아키텍처와 언어의 기본값.
Java 는 자기 키가 없으므로, Java 빌드는 `ts:` 만 적어 TypeScript 규칙을 고르고,
그 `elcore3` 는 Java 기본값을 실행합니다:

```yaml
    publisher:
      rules:
        ts: [ts-model]                           # elcore3ts; elcore3 (Java) runs its default
```

- 맵에 `ts:` 만 있는 Kotlin 빌드도 같습니다(그 `elcore3` 는 Kotlin 기본값을 실행). 맵에 `kt:` 만 있으면
  `elcore3ts` 는 `ts-model` 을 실행합니다.
- Java 빌드는 자기 서버 목록과 `ts:` 를 `env.yml` 에 함께 적을 수 없습니다: 서버의 목록은 목록이고,
  맵에는 Java 키가 없습니다.
- 어떤 실행도 읽지 않는 키(`java:`, `kts:` 같은 오타)는 빠지고, 읽히는 키를 알려 주는 DSL 경고가 나옵니다:
  `publisher.rules has a key no run reads: java - the keys are kt (a Kotlin build's elcore3) and ts (elcore3ts)`.
- `kt:` 아래의 Java 번들은 목록에서와 같이 Kotlin 빌드를 멈춥니다(위의 "잘못 조합하면 실패합니다" 참고).
- `ossie-export` 는 서버 규칙 세트입니다: 서버의 목록(Kotlin 빌드에서는 `kt:`)이나 플러그인의 `rules = [...]` 에 적습니다.
  `ts:` 아래에만 적으면 내보내기가 켜지지 않습니다(3.0.261121 부터).
- 다른 표기는 읽히지 않고, 경고도 없습니다: `publisher:` 아래 `rules:` 옆의 따옴표 친 `"rules.kt":`, 또는
  `config:` 아래의 `"publisher.rules.kt":` 키. 실행이 어떤 목록을 썼는지는 `-PlistRules` 가 보여 줍니다.

### 번들 조합

번들은 이름을 나열해 조합합니다. 언어 번들과 아키텍처 규칙은 **서로 다른 축**이라
같이 적습니다.

```yaml
    publisher:
      rules: [jpa-springboot-kt, ddd-aggregate]   # Kotlin + 애그리거트 경계
```

언어별로 미리 묶인 번들이 있으면 그걸 쓰는 편이 낫습니다 — `ddd-springboot` 와
`ddd-springboot-kt` 는 같은 읽기의 두 언어 판이고, 다른 점은 언어가 정하는 것뿐입니다
(값 객체를 Lombok 으로 만드느냐, 언어로 만드느냐). 위의 "언어별로 다르게 도달하는
규칙" 표가 각 규칙이 어느 언어에 닿는지를 말합니다.

### 규칙 하나만 끄기

```yaml
    publisher:
      suppress: [jpa-comment]   # @Comment 애노테이션을 더 이상 붙이지 않음
```

`suppress`의 값은 `@Rule(value = ...)`에 적힌 id입니다.

---

## 3. 규칙 작성

> **프로젝트에서 우리 팀 규칙을 더하려는 경우**(규칙 모듈, `elasticore { rules = [...] }`, 새 파일 종류,
> 테스트까지)는 예제 중심의 `elasticore-ddd-customize-guide.md` 를 먼저 보세요.
> 이 장은 ElastiCORE 자체의 규칙을 고치는 사람을 위한 API 참조입니다.

### 3.1 최소 형태

```java
package kr.co.acme;

import io.elasticore.base.model.pub.rules.AnnoCode;
import io.elasticore.base.model.pub.rules.CodeRules;
import io.elasticore.base.model.pub.rules.EntitySpec;
import io.elasticore.base.model.pub.rules.FieldSpec;
import io.elasticore.base.model.pub.rules.Rule;

import static io.elasticore.base.model.pub.rules.Ctx.ctx;

public class AcmeRules implements CodeRules {

    /** @masked 필드에 사내 표준 애노테이션을 붙인다. */
    @Rule(value = "acme-masked", target = "dto", order = 50)
    void masked(EntitySpec e, FieldSpec f) {
        if (!f.hasDsl("masked")) return;
        ctx(e).field(f).ensure(AnnoCode.of("kr.co.acme.security.Masked"));
    }
}
```

`CodeRules`는 표식(marker) 인터페이스입니다. 구현할 메서드가 없고,
`@Rule`이 붙은 메서드가 규칙이 됩니다.

### 3.2 `@Rule` 속성

| 속성 | 기본값 | 의미 |
|---|---|---|
| `value` | (필수) | 규칙 id. 추적과 `suppress`에 쓰입니다 |
| `target` | `"entity"` | 어떤 아티팩트에 기여하는가 |
| `order` | `0` | 낮을수록 먼저. 같으면 등록 순서 |
| `phase` | `HEAD` | `HEAD`는 필드 규칙보다 먼저, `TAIL`은 나중 |

`target`은 env.yml의 네임스페이스 키와 같은 단어를 씁니다:
`entity`, `dto`, `srchdto`, `enum`, `repository`, `service`, `control`, `mapper`, `port`, `Q` 등.

### 3.3 메서드 시그니처가 호출 시점을 정합니다

| 시그니처 | 언제 |
|---|---|
| `(EntitySpec e)` | 엔티티마다 한 번 |
| `(EntitySpec e, FieldSpec f)` | 필드마다 한 번 |
| `(DomainSpec d)` | 도메인마다 한 번 (Q, mapper, 지원 타입) |
| `(EnumSpec e)` | 열거형마다 한 번 |
| `(ProtoServiceSpec p)` | proto 포트마다 한 번 |

메서드는 `void`이고 접근 제어자는 없어도 됩니다.

### 3.4 실행 순서

```
HEAD 엔티티 규칙  →  필드 규칙(필드별)  →  TAIL 엔티티 규칙
```

파일 셸 규칙(`importList`, `classDeclaration` 등을 채우는 것)은 보통
`phase = TAIL, order = 90`입니다 — 모든 필드 규칙이 import를 등록한 **뒤에**
import 목록을 렌더링해야 하기 때문입니다.

---

## 4. 모델 읽기 — Spec

### `FieldSpec` — 자주 쓰는 것

```java
f.name()                 // 필드 이름
f.capitalName()          // 접근자용 대문자 시작 이름
f.typeName()             // 선언 타입
f.coreItemType()         // List<X>의 X, 아니면 자기 타입
f.required()             // ! 로 표시됐는가
f.isList()               // List<...> 인가
f.isBaseType()           // 원시/래퍼/문자열인가
f.isBaseItemType()       // 아이템 타입이 그런가
f.isEntityRef()          // 엔티티 참조인가
f.label()                // 주석에 쓸 설명

f.hasDsl("id")                     // @id 가 있는가 (대소문자 무시)
f.hasDslAny("min", "minval")       // 별칭 중 하나라도
f.dslValue("length")               // @length(200) 의 200
f.dslValueAny("label", "desc")     // 먼저 맞는 것
```

### `EntitySpec`

```java
e.getName()              // 엔티티 이름
e.pkg("dto")             // 네임스페이스 (env.yml의 키)
e.fields()               // 자기 필드
e.allFields()            // 상속 포함
e.dtoFields()            // DTO 쪽 필드
e.pkFields()             // @id/@pk 필드들
e.parentName()           // @extend 대상
e.hasMeta("expose")      // 메타 애노테이션
e.metaValue("dynamicupdate")
e.isKnownEnum(type)      // 모델이 아는 열거형인가
```

> `Field.getType()`은 private입니다. 타입은 `FieldSpec`을 통해 읽으세요.

### 기본 규칙 세트가 알아내 주는 것 (3.0.261123 부터 public)

계약 테스트가 이것들을 읽으므로(패키지 `io.elasticore.base.model.pub.rules.base` 와 `.ddd`) 직접 쓴 규칙도 읽어도 됩니다 - 규칙
세트의 다른 도우미처럼 모양은 버전 사이에 바뀔 수 있습니다:

| 호출 | 답 |
|---|---|
| `ServiceAccessRules.level(e, "update")` | 연산의 수준, `AccessPolicy` 가 읽는 대로: 자기 항목, 없으면 `*`, 없으면 `admin`; `@access` 가 없으면 `public` |
| `ServiceAccessRules.keyGenerated(pk)` | 키를 보내지 않고 만들어 내는지(시퀀스, `@genid`, `@jpa:GeneratedValue`) |
| `DddInvariantRules.declaredPromises(e)` | 리스너가 검사하는 루트의 `@invariant` 조건, 순서대로, 각각 `{condition, code}` |
| `DddStateRules.stampedStates(e)` | 이동이 쓰는 스탬프, 각각 `{field, lifecycle field, state}` |
| `DddCommandRules.kebab("shipPartially")` | `ship-partially`, 명령의 경로 조각 |

---

## 5. 코드 쓰기 — `SourceCode` / `FieldCode` / `AnnoCode`

`ctx(spec)`이 그 아티팩트의 `SourceCode`를 돌려줍니다.

### 5.1 필드 단위 — `FieldCode`

```java
ctx(e).field(f)
      .ensure(anno)          // 없으면 추가 (권장)
      .add(anno)             // 무조건 추가
      .merge(anno)           // 같은 애노테이션에 속성 병합
      .replace(anno)         // 교체
      .removeAnnotation(fqcn)
      .type("String")        // 선언 타입 변경
      .rename("nameFrom")    // 이름 변경
      .initial("0")          // 초기값
      .before("/* ... */")   // 선언 위에
      .after("...")          // 선언 아래에 (별도 멤버)
      .comment("...");
```

필드를 아예 빼려면 `ctx(e).removeField(f)`,
아티팩트 자체를 만들지 않으려면 `ctx(e).dontMake()`.

### 5.2 애노테이션 — `AnnoCode`

**문자열을 이어 붙여 애노테이션을 만들지 마세요.** `AnnoCode`가 그 일을 합니다.

```java
AnnoCode.of("jakarta.persistence.Column")
        .val("name", "user_id")        // name = "user_id"  (따옴표 붙음)
        .valRaw("length", "%d", 200)   // length = 200      (그대로)

AnnoCode.of(VALIDATION, "NotNull")     // 포맷 + 단순 이름
AnnoCode.of("...JsonInclude").valueRaw("...Include.NON_NULL")   // value = ...
AnnoCode.of("...").qualified()         // 완전한 이름으로 렌더링
AnnoCode.of("...").block("  ")         // 속성을 줄마다
```

중첩 목록(`indexes = {...}`)은 `AnnoCode.AnnoList.of(...)`를 씁니다.
괄호가 Java의 `{}`인지 Kotlin의 `[]`인지는 렌더러가 압니다.

### 5.3 템플릿 슬롯 — `SourceCode`

```java
c.var("packageName", e.pkg("dto"))          // ${packageName}
c.var("className", "%sDTO", e.getName())    // 포맷 사용
c.varLine("methodList", "...")              // 슬롯에 한 줄 추가
c.varLines("importList", list)              // 여러 줄
c.line("forward", "...")                    // 이름 붙은 블록에 (mapper 등)
c.addImport("%s.%s", pkg, name)             // import 등록
c.renderImports()                           // 실제 사용된 것만 렌더
c.renderFieldBlock(1)                       // 필드 블록 (빈 줄 수)
c.ensureClassAnnotation(anno)
c.renderClassAnnotations()
c.template("dto")                           // 다른 스켈레톤 사용
```

> `var(key, null)`은 **무시**됩니다(저장 안 함). 빈 문자열을 원하면 `""`를 넘기세요.
> 해결되지 않은 `${key}`가 있는 줄은 통째로 빈 줄이 됩니다 — 오류가 아닙니다.

---

## 6. 언어 이음새 — `Syntax`

**이것이 이 아키텍처에서 가장 중요한 규칙입니다.**

> 규칙 안에 언어 분기(`if (kotlin) ... else ...`)를 넣지 마세요.
> 규칙은 *무엇을* 낼지만 말하고, *어떻게* 쓸지는 `Syntax`가 답합니다.

이유: 공통 규칙에 분기를 하나 넣을 때마다 **Kotlin을 고치다 Java를 깨뜨릴 자리**가
하나씩 늘어납니다. 이음새를 거치면 그 자리가 구조적으로 생기지 않습니다.

```java
Syntax s = ctx(e).syntax();

s.importLine(fqcn)                  // import x;      /  import x
s.declaration(mod, type, name, init, required)
s.typeName("Integer")               // Integer        /  Int
s.nullableType("String")            // String         /  String?
s.classLiteral("X")                 // X.class        /  X::class
s.javaClassLiteral("X")             // X.class        /  X::class.java
s.statement("return x")             // return x;      /  return x
s.methodSignature(mod, ret, name, params)
s.parameter("String", "x")          // String x       /  x: String
s.getter("dto", "name")             // dto.getName()  /  dto.name
s.setter("to", "name", v)           // to.setName(v)  /  to.name = v
s.setterRef("to", "name")           // to::setName    /  { v -> to.name = v }
s.localVar(type, name, init)        // T x = init;    /  val x = init
s.newInstance("X", "")              // new X()        /  X()
s.lambda("e", body)                 // e->body        /  { e -> body }
s.sam(type, params, body)           // (p) -> body    /  Type { p -> body }
s.notNull("x")                      // x              /  x!!
s.escapeName("in")                  // in             /  `in`
s.cast("short", "1")                // (short) 1      /  1.toShort()
s.overriding()                      // public         /  override
s.injectedProperty(type, name)      // private final T x;  /  val x: T,
s.needsImport(fqcn)                 // 이미 스코프에 있는 타입은 제외
```

### 이음새가 JVM 모양인 부분

TypeScript를 붙여보고 알게 된 것: **27개 중 8개는 JVM 개념**입니다.
`classLiteral`, `javaClassLiteral`, `sam`, `samBlockOpen`, `samBlockClose`,
`lambdaReturn`, `injectedProperty`, `overriding`.

TypeScript는 이들을 **답하지 않고 예외를 던집니다.** 그럴듯한 값을 돌려주면
JVM을 가정한 규칙이 조용히 통과해서 말이 안 되는 코드를 내기 때문입니다.
실제로 `dto-jsonview`가 여기 걸렸고, 그래서 그 규칙이 `supportsAnnotations()`를
먼저 묻도록 고쳤습니다.

`importLine`은 **진짜로 깨진 하나**입니다. 완전한 이름이 곧 import인 언어를
전제로 만들어졌는데, TypeScript의 import는 **모듈 경로 + 이름**이고 완전한
이름은 경로에 대해 아무 말도 하지 않습니다.

### 이음새로 풀 수 없는 것

문법이 아니라 **역할**이 다르면 이음새로 풀리지 않습니다. 그럴 때는
**규칙을 분리하고 번들이 고르게** 하세요 — 분기가 아니라.

예:

- Lombok은 Java 전용 도구입니다. `@Builder.Default`는 Kotlin에서 "다르게 쓰는" 게
  아니라 **아예 없는 개념**입니다 → Java 전용 규칙으로 분리
- Java는 `Specification sp` 파라미터를 재대입하며 조건을 누적하지만,
  **Kotlin은 파라미터를 재대입할 수 없습니다** → 셸을 언어별로 분리

이것이 `MapperBaseRules`(공유 결정)와 `MapperAssembleRules` /
`KotlinMapperAssembleRules`(언어별 셸)로 나뉜 이유입니다.

---

## 7. 스켈레톤(`.tmpl`)

```
resources/elasticore-template/
    entity.tmpl          # 2.x 호환
    v3/entity.tmpl       # 정리 모드
    kt/entity.tmpl       # Kotlin
    ts/dto.tmpl          # TypeScript
```

`target`, 템플릿 파일 이름, env.yml 네임스페이스 키는 **같은 단어**입니다.
따로 매핑표가 없으므로 어긋날 일이 없습니다.

v3에 자기 스켈레톤이 없는 타깃은 호환 스켈레톤으로 떨어집니다.
**단, 언어가 다르면 떨어지지 않고 예외가 납니다** — 폴백은 Java로 쓰여 있어서
`.kt` 파일에 Java가 조용히 들어가는 것을 막습니다. `.proto`처럼 어느 언어도 아닌
아티팩트만 예외입니다.

---

## 7.5 생성 파일의 소유권 (elcore3)

3.0 코드의 생성 파일은 Java·Kotlin 을 포함해 모두 첫 줄 표시 없이 **병합**됩니다: 고친 내용은 남고 DSL 의 변경도
들어오며, 한 번만 생성하는 파일은 깔끔하게 합쳐지는 변경만 받고 나머지는 경고합니다(`.elasticore/generated-base.zip`,
`elasticore-env-guide.md` 9-2 절). 아래 표는 **첫 줄 표시가 있는 파일**의 규칙입니다 - `output = 'v2'`, `merge = false`,
그리고 병합하는 프로젝트에서 기준을 확인할 수 없어 아직 표시가 남은 파일(9-2 "표시가 있던 프로젝트"). 표시를 쓸 때 매퍼
XML·SQL·properties·`.proto`·TypeScript 는 `<!-- //ecd:... -->`, `-- //ecd:...`, `//ecd:...` 이고, `orm.xml` 과 메시지
파일은 매번 새로 씁니다.

| 파일 상태 | 동작 |
|---|---|
| `//ecd:` 해시 + 관리 파일, 내용이 해시와 같음 | DSL 에 맞춰 다시 씀 |
| `//ecd:` 해시 + 관리 파일, 사용자가 수정함 | 건너뜀 (`-Pforce` 로 덮어씀) |
| `Initially generated ... no longer managed` 표식, **한 번도 수정 안 함** (해시 일치) | DSL 에 맞춰 다시 씀 — 예: 엔티티에 `@readonly` 를 추가하면 컨트롤러의 쓰기 엔드포인트가 사라짐 |
| 같은 표식, 사용자가 수정함 | 사용자 것 — 건너뜀. 단 아래 두 가지는 계속 맞춰 줌 |
| `//ecd:` 줄이 없음 | 사용자 것 — 건너뜀 (2.x 와 동일) |

사용자 소유가 된 파일에 대해 생성기가 여전히 해 주는 일:

- **`@behavior` 엔티티의 테이블 어노테이션**: `@Entity`/`@Table`/`@DynamicUpdate`/`@Audited` 등은
  DSL 에 맞춰 교체하고, 사용자가 붙인 다른 어노테이션과 본문은 그대로 둡니다.
  여러 줄로 나눠 쓴 어노테이션은 건드리지 않고 경고합니다.
- **확장 서비스의 생성자**: 코어 서비스 생성자가 바뀌었을 때(예: 헥사고날 전환) 파일에 생성자 외
  코드가 없으면 다시 쓰고, 있으면 새 `super(...)` 를 경고로 알려 줍니다.
- 코어 서비스 생성이 실패한 실행에서는 확장 서비스·컨트롤러를 만들지 않습니다
  (실패한 모양으로 한 번만 생성된 파일이 남지 않도록).
- 보존 블록(`// !---------- ... ------------!`) 안의 코드는 관리 파일이 다시 쓰일 때도 유지됩니다.

### Kotlin 예약어가 든 패키지

헥사고날 관례 패키지 `adapter.in.web` 의 `in` 은 Kotlin 예약어입니다. Kotlin 산출물에서는
패키지·import·정규화 이름의 예약어 조각을 자동으로 `` `in` `` 처럼 감쌉니다(문자열 리터럴 제외).
직접 작성하는 Kotlin 파일에서도 `package com.acme.adapter.`in`.web` 로 써야 합니다.

## 8. 지켜야 할 것

1. **문자열 이어붙이기 금지.** `"@Column(name = \"" + n + "\")"` 대신 `AnnoCode`,
   그 외에는 `String.format` 또는 `Formatted`를 쓰세요.
   `Formatted.text(fmt, args)`는 포맷 인자 개수를 **호출 지점에서** 검증합니다.
2. **주석은 영어로.** `elasticore-base`의 Java 소스에는 **ASCII만** 씁니다 —
   한글 Windows(MS949)에서 컴파일이 깨집니다. `→` 대신 `->`.
3. **파일 입출력은 UTF-8.** `FileWriter`/`FileReader` 금지.
4. **공통 규칙에 언어 분기 금지.** 6절 참조.
5. **새 규칙은 경고를 내되 예외를 던지지 않습니다.** 모델 로딩 중 검증은
   `DSL_WARN`으로 기록합니다.

---

## 9. 검증

규칙을 고쳤으면 **반드시** 아래를 통과시키세요.

```bash
# 1. 단위 테스트
./gradlew :elasticore-project:elasticore-base:test

# 2. 2.x 출력과 같은가 (호환 모드)
./gradlew elcoreRulesCheck -Pstrict

# 3. 생성 -> 컴파일 -> 실행 (Kotlin + TypeScript)
./gradlew :elasticore-project:elasticore-template-kt:elcore3Verify

# 4. 생성된 TypeScript 를 node 로 실행
./gradlew :elasticore-project:elasticore-template-kt:elcore3tsTest
```

> **타입 체크만으로는 부족한 이유가 이 언어에 하나 있습니다.** 소수가 문자열로
> 오므로, 손으로 쓴 `order.totalAmount > 100` 은 컴파일러가 받아들이고 JavaScript 가
> 금액과 무관하게 false 를 답합니다 — 이 언어가 부르는 유일한 결함이 정확히 타입
> 체크가 볼 수 없는 것입니다. 그래서 생성된 불변식과 샘플이 직접 쓴 규칙은 node 로 **실행**됩니다.

> 검증 태스크는 **생성 트리를 먼저 비웁니다.** generate-once 마커가 붙은 파일은
> 규칙을 고쳐도 재생성되지 않아서, 낡은 파일이 검사되고 통과로 보고될 수 있습니다.
> 실제로 이 프로젝트에서 한 번 그렇게 됐습니다.

**2번이 핵심입니다.** 호환 모드의 출력이 2.x와 한 글자라도 달라지면 실패합니다.
기존 사용자의 생성 코드가 바뀌지 않는다는 보증이 이것입니다.

의도한 차이는 `RulesVerifyRunner.ACCEPTED_DIFFS`에 **이유와 함께** 등록합니다.

### Gradle 플러그인 (권장)

태스크를 손으로 쓰는 대신 플러그인을 적용합니다.

`settings.gradle` (프로젝트당 한 번):

```gradle
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}
```

`build.gradle`:

```gradle
plugins {
    id 'io.elasticore' version '3.1.0-rc1'
}

elasticore {
    architecture = 'ddd'       // layered | ddd | hexagonal
    language     = 'kotlin'    // java | kotlin | typescript
}
```

`elcore` 와 `elcore3` 태스크가 생기고, `compileJava` 는 생성을 기다립니다.

**`elasticore { }` 블록을 쓰지 않으면 아무것도 달라지지 않습니다.** 규칙
프로퍼티가 하나도 전달되지 않고, 생성기는 원래 가던 길을 그대로 갑니다.
기본값을 `layered` 로 "정해두는" 것과 아예 전달하지 않는 것은 다릅니다.

**아키텍처와 언어는 따로 적을 수 없습니다.** 두 단어가 `RulesConfig` 에서
하나의 번들과 하나의 언어 스위치로 합성되므로, 번들과 스위치가 어긋나는
경우가 생기지 않습니다. 플러그인은 이 표를 갖고 있지 않고 두 단어를 그대로
넘깁니다.

#### 멀티 모듈

루트에 적용하면 `src/main/resources/blueprint` 를 가진 하위 모듈을 자동으로
찾습니다. 손으로 쓰던 태스크와 달리 특정 모듈 이름이 박히지 않습니다.

```gradle
elasticore {
    modules = ['core-domain', 'app-admin']   // 자동 탐색을 덮어쓰고 싶을 때만
}
```

#### 기존 스위치

`-Pdomain=shop`, `-Pmode=valid`, `-Pforce`, `-Pv3`, `-Pv2`, `-Pkt`, `-Pts` 모두 그대로
전달됩니다. 플러그인을 도입한다고 명령어가 바뀌지 않습니다.

#### 어느 세대의 코드인가 (`output`)
> **동작:** layered Java 의 `output = 'v2'` · **안 됨:** ddd, hexagonal, Kotlin 이나 프로젝트 자체 룰셋과 함께 쓴 `output = 'v2'` (빌드 중단)

3.0.261028-rc3 부터 플러그인은 아무것도 선언하지 않은 레이어드 Java 프로젝트에 **3.0 코드**(`jpa-springboot-v3`)를
생성합니다. 2.x 생성기가 쓰던 코드를 유지하는 프로젝트는 한 줄로 정합니다:

```gradle
elasticore {
    output = 'v2'      // 2.x 의 코드. 빌드는 2.x 생성기(elcore)를 부르고, elcore3 도 2.x 호환 코드를 씁니다
}
```

| 설정 | 생성되는 코드 |
|---|---|
| 없음 | 3.0 코드. 단 2.x 가 생성한 소스(첫 줄 `//ecd:..._V1.x`/`_V2.x`)가 있거나 마지막 `elcore3` 실행이 2.x 호환이었으면(`build/elasticore/server.mode`) **아무 소스도 쓰지 않고 멈추고** 고르라고 알립니다 |
| `output = 'v3'` / `-Pv3` | 3.0 코드 (2.x 소스가 있어도 - 옮기겠다는 선택) |
| `output = 'v2'` / `-Pv2` | 2.x 코드. 레이어드 Java 만 됩니다 - 헥사고날·DDD·Kotlin·프로젝트 규칙과 함께 쓰거나, 도메인 `env.yml` 이 v3 에만 있는 규칙(`jpa-springboot-v3`, `ddd-...` 등)을 적고 있으면 거절합니다. `rules = ['ossie-export']` 는 함께 쓸 수 있습니다 - 코드를 쓰지 않고, 2.x 생성기도 시맨틱 모델을 내보냅니다 |
| 도메인 `env.yml` 의 `publisher.rules: [jpa-springboot]` | 2.x 코드 (3.0.261028-rc3 전의 초기화 마법사가 레이어드 Java 에 적던 값) |

`-Pv2`·`-Pv3` 는 그 한 번의 실행만 정합니다. 매번 적는 것을 잊으면 다른 코드가 생성되므로, 프로젝트의 선택은
`output` 으로 적습니다. 3.0 코드로 옮길 때 달라지는 동작은 `elasticore-migration-guide.md` 에 있습니다.

#### TypeScript 클라이언트 (`elcore3ts`, `typescriptClient`)

`src/main/ts` 의 TypeScript 클라이언트는 `elcore3ts` 태스크만 씁니다. `build`·`compileJava` 는 그 태스크를 부르지 않으므로,
모델을 바꾼 뒤 그대로 두면 클라이언트에 새 필드·엔티티가 없습니다. 빌드가 함께 쓰게 하려면:

```gradle
elasticore {
    architecture     = 'hexagonal'
    typescriptClient = true      // 기본 false. elcore3 다음, 컴파일 전에 elcore3ts 를 실행
}
```

이 설정이 없는데 `src/main/ts` 에 생성된 `.ts`(`.elasticore/generated-base.zip` 에 있거나 첫 줄이 `//ecd:`)가 있고, 그 클라이언트가 지금 모델로 만들어진 것이 아니면
`elcore3` 가 끝에 한 번 경고합니다:
`[elcore3] .../src/main/ts holds a generated TypeScript client made from an older model - run the elcore3ts task after a
model change, or set typescriptClient = true in the elasticore { } block so the build runs it.`
`elcore3ts` 는 만든 모델(블루프린트 도메인 폴더의 `.yml` 전부, 그리고 `architecture`·`language`·`rules` 설정과 ElastiCORE
버전)의 지문을 `build/elasticore/ts-client.model` 에 남기고, `elcore3` 는 그 지문이 지금과 같으면 말하지 않습니다 - 빌드
스크립트의 다른 태스크(`webBuild` 등)가 `elcore3ts` 를 부르는 프로젝트도 바꾼 것이 없으면 조용합니다. `build` 폴더를
지우면 `elcore3ts` 를 다시 돌릴 때까지 `elcore3` 가 매번 알려 줍니다.

**어떤 컴파일러 설정에서 컴파일되는가.** 클라이언트는 새 Vite + React 프로젝트(create-vite 의 `tsconfig.app.json`)가
켜는 검사로 컴파일됩니다: `strict`, `noUnusedLocals`, `noUnusedParameters`, `noFallthroughCasesInSwitch`,
`isolatedModules`, `verbatimModuleSyntax`, `erasableSyntaxOnly`(마지막은 TypeScript 5.8 이상). 타입으로만 쓰는 이름은
`import type` 으로 가져오고, `ApiError` 는 필드를 생성자 parameter property 가 아니라 선언으로 가지며,
`validateXxx(value, partial)` / `validateXxxCodes` 는 검사하는 필드 중 필수가 없으면 둘째 파라미터 이름이
`_partial` 입니다 - 부르는 방법은 같습니다. 직접 쓰는 페이지에서도 DTO 는 같은 방식으로 가져옵니다:
`import type { OrderDTO } from './OrderDTO'`.

**어디로 보내고, 모든 요청에 무엇을 싣는가 (`configureApi`).** 기본은 같은 origin 에 `fetch` 로,
`Content-Type: application/json` 만 실어 보냅니다. 나머지는 시작할 때 한 번 `apiSupport.ts` 의 함수로 정합니다:

```ts
configureApi({
    baseUrl: 'https://api.example.com',            // setApiBaseUrl 과 같음
    init: { credentials: 'include' },              // 다른 origin 에 있는 API 의 세션 쿠키
    // init: async () => ({ headers: { Authorization: 'Bearer ' + await token() } }),  // 요청마다 읽음
    // fetch: myFetch,                             // 테스트의 것, 또는 서버 프레임워크의 것
});
await OrderApi.findById(7, { signal: controller.signal });   // 모든 함수가 마지막에 그 호출의 RequestInit 를 받음
```

헤더는 합쳐집니다: `Content-Type`, 그다음 `init` 의 것, 그다음 호출의 것 - 뒤의 것이 이깁니다. 서버(SSR)에서는
이 설정을 서버가 동시에 처리하는 모든 요청이 함께 씁니다: 들어온 요청의 쿠키는 `init` 함수 안에서 그 요청의
컨텍스트로 읽거나, 그 호출에 넘기세요. 둘 다 부르지 않는 클라이언트는 지금까지와 똑같이 보냅니다.

`-PlistRules` 는 생성하지 않고, 도메인마다 지금 선택된 규칙을 파일 종류(target)별로 실행 순서대로
보여 줍니다(`suppress` 에 쓰는 id 포함). 파일을 만들거나 지우지 않습니다.

#### 프로젝트의 규칙 더하기

```gradle
elasticore {
    rules = ['com.acme.rules.AcmeDddRules']   // 고른 번들 뒤에 더해짐
}
dependencies {
    elasticore project(':acme-rules')          // 생성기 클래스패스 (애플리케이션에는 안 들어감)
}
```

`elasticore` 설정에 무엇을 더해도 `elasticore-base` 는 빠지지 않고, 여기 선언한 모듈은 생성을 기다리지
않고 먼저 컴파일됩니다. 예제와 테스트 방법은 `elasticore-ddd-customize-guide.md`.

#### 런타임을 프로젝트의 사본으로 (`runtimePackages`)
> **동작:** 3.0 코드 - Java 와 Kotlin, 모든 아키텍처 · **안 됨:** `output = 'v2'` (경고와 함께 무시)

생성된 코드는 ElastiCORE 런타임을 씁니다: `elasticore-springboot3`(또는 `-springboot4`, 클래스가 같은 패키지에 있음)과
`elasticore-base` 의 몇 개 클래스. ElastiCORE jar 를 배포에 넣을 수 없는 프로젝트 - 외부 라이브러리 규정, 자체 포크 -
는 코드를 자기 패키지를 향해 생성하고, 그 클래스들의 사본을 직접 가질 수 있습니다. 그러면 애플리케이션은 ElastiCORE jar 없이
컴파일되고 실행됩니다. 생성기는 여전히 빌드에서, 자기 클래스패스로 돕니다.

```gradle
elasticore {
    architecture = 'hexagonal'
    language     = 'java'
    runtimePackages = [
        'io.elasticore.springboot3': 'com.test.springboot',
        'io.elasticore.runtime'    : 'com.test.runtime',
        'io.elasticore.base.util'  : 'com.test.util',
    ]
}
```

**이름이 바뀌는 규칙**

- 접두어만 바뀌고 하위 패키지와 클래스 이름은 그대로입니다:
  `io.elasticore.springboot3.validation.NotFoundException` 은 `com.test.springboot.validation.NotFoundException` 이 됩니다.
- 생성된 텍스트 어디서나: import, 그리고 코드 안의 정규화된 이름 -
  `@ExceptionHandler(io.elasticore.springboot3.validation.NotFoundException.class)`,
  `io.elasticore.base.util.StringUtils.camelToSnake(...)`, `io.elasticore.springboot3.entity.FixedAtCreation.check(...)` -
  Java 와 Kotlin 모두, 그리고 그 실행이 옆에 쓰는 리소스에서도.
- 패키지 단위(세그먼트)로만 맞춥니다: `io.elasticore.springboot3` 는 `io.elasticore.springboot3x` 에 맞지 않습니다.
- 가장 긴 키가 먼저입니다: `'io.elasticore.springboot3'` 옆의 `'io.elasticore.springboot3.security'` 가 security 클래스를 가져갑니다.
- 키는 `io.elasticore.` 로 시작하고 런타임의 패키지를 가리킵니다: 프로젝트의 namespace 를 덮는 키
  (`io.elasticore.sample.shop` 프로젝트의 `'io.elasticore.sample': ...`)는 거절합니다. 값은 Java 와 Kotlin 모두에서 패키지
  이름이어야 하고(`com.acme.in` 은 아님: `in` 은 Kotlin 키워드), `io.elasticore` 아래가 아니어야 하며, 프로젝트의 namespace 도,
  그것을 담는 패키지도 아니어야 합니다(`com.acme.shop` 프로젝트의 `com.acme.shop`: 사본은 `com.acme.shop.runtime` 에).
  아니면 아무것도 생성하기 전에 빌드가 실패합니다.
- 설정하지 않으면 생성된 코드는 바이트 하나까지 지금과 같습니다.
- 텍스트는 병합되고 `.elasticore/generated-base.zip` 에 들어가기 전에 바뀌므로 파일과 그 베이스가 같습니다.
- **이미 생성된 프로젝트에서 켤 때.** 병합되는 파일 - `.elasticore/generated-base.zip` 에 있는 파일 - 은 병합 전에 모든 쪽이 바뀝니다:
  캐시의 베이스, 개발자가 둔 파일, 새 텍스트. 개발자의 수정은 제자리에 남고 나머지와 함께 이름이 바뀌며(직접 더한 런타임
  클래스 import 도 매핑된 것으로), 충돌은 설정이 없을 때처럼 개발자의 수정과 DSL 의 변경이 만나는 곳에만 생깁니다. 실행이 쓰지
  않는 파일 - 베이스가 없는 파일(`SKIP(user-owned)`, `SKIP(not in the cache)`), 또는 DSL 이 더는 만들지 않지만 개발자의 소스가
  써서 남겨 둔 파일 - 은 바꾸지 않습니다.
  실행이 그 파일을 알려 주고(아래), import 는 직접 고치세요. 이름만 바뀐 파일은
  `RENAMED(your edits kept; ...)`, 개발자의 것으로 남긴 파일은 `KEPT(...; the runtime's packages renamed)` 로 알립니다.
- **바꾸거나 없앨 때.** `.elasticore/generated-base.zip` 는 텍스트마다 그것을 바꾼 매핑을 같은 저장에서 함께 남깁니다. 그래서 한
  도메인만 생성한 실행(`-Pdomain`), 중간에 멈춘 실행, 모델 검사가 실패한 실행도 모든 텍스트를 제 매핑과 짝지어 둡니다.
  매핑이 다르면, 병합되는 파일의 베이스와 파일을 그 파일에 남은 매핑에서 되돌린 뒤 새 매핑으로 바꿉니다
  (설정을 없애면 `io.elasticore` 로 되돌립니다). 그래서 수정은 남고 진짜 충돌만 남으며, 실행은
  `changed since the last run` 이라고 알립니다. 실행이 쓰지 않는 파일이 이전 매핑의 패키지를 아직 부르면 알려 줍니다.
  이름으로 되돌릴 수 없는 이전 매핑(두 키가 한 값, 한 값이 다른 값 아래), 또는 그 키나 값이 프로젝트의 이름을 바꿀
  이전 매핑은 그렇다고 알리고, 그 파일들은 새 매핑만으로 바꿉니다.
  설정을 없애면 사본에 직접 더한 클래스(`com.acme.rt.validation.MyNotFound`)도 `io.elasticore` 로 되돌아가는데,
  거기에는 그런 클래스가 없습니다: 그 참조는 직접 고치세요. 설정 없이 모든 도메인을 생성한 실행은
  `build/elasticore/runtime-classes.txt` 를 지우며, 설정이 없는 캐시는 매핑을 남기지 않습니다.
- Kotlin 에 `mapping: xml`: 도메인 클래스에 매핑된 `@com.test.springboot.entity.PersistentModel` 이 붙으므로, all-open 과
  no-arg 플러그인도 그것을 적습니다: `allOpen { annotation 'com.test.springboot.entity.PersistentModel' }`, `noArg` 도
  같습니다(`elasticore-env-guide.md`, `mapping: xml`).
- 바꾸지 않는 것: `blueprint/schema.yml` 과 Ossie 내보내기는 모델을 설명하고, 런타임의 타입 이름
  (`io.elasticore.springboot3.domain.Money`)도 그 설명에 들어 있습니다. 컴파일되지 않습니다.
- `elcoreGraphQl` 은 사본의 스키마 작성기(`com.test.springboot.graphql.GraphQlSchemaWriter`)를
  애플리케이션의 클래스패스에서 실행합니다.

**실행이 알려 주는 것**

```
[elcore3] runtime   : io.elasticore.base.util -> com.test.util, io.elasticore.runtime -> com.test.runtime, ...
[elcore3] runtimePackages: the generated code uses 38 runtime class(es) your packages have to provide - build/elasticore/runtime-classes.txt
  com.test.runtime.security.TransformPermissionChecker
  com.test.springboot.entity.*
  com.test.springboot.validation.NotFoundException
  ...
```

- 목록은 생성된 파일이 이제 프로젝트 패키지 아래에서 부르는 클래스로, 한 줄에 하나씩이며, 모든 도메인을 생성한 실행이
  `build/elasticore/runtime-classes.txt` 에도 씁니다(`-Pdomain` 은 출력만). 와일드카드 import(`com.test.springboot.entity.*`)는
  그 패키지를 뜻합니다: 패키지를 통째로 복사하세요. 중첩 클래스(orm.xml 의 `Money$JpaConverter`)는 그것을 담은 클래스
  (`Money`), 곧 복사할 파일로 적습니다. 프로젝트 자신의 패키지 아래의 사본(`com.acme.shop` 프로젝트의
  `'io.elasticore.springboot3': 'com.acme.shop.runtime'`)도 다른 것과 똑같이 적습니다.
- 생성된 파일이 아직 부르는 `io.elasticore` 아래의 패키지마다, 파일과 함께 경고합니다: 덮는 키가 없거나 - 키를 더하세요 -
  실행이 쓰지 않은 파일(개발자의 것, 또는 개발자의 소스가 써서 남겨 둔 것)에 있거나 - 그 import 를 고치세요.
  프로젝트 자신의 패키지(기본 패키지가 `io.elasticore` 아래인 프로젝트)는 세지 않습니다.
  직접 쓴 소스는 읽지 않습니다.

**프로젝트가 갖춰야 하는 것**

1. 목록의 클래스와, 그 클래스들이 다시 쓰는 클래스. 소스 jar 에서: `elasticore-springboot3-<version>-sources.jar`
   (Spring Boot 4 는 Jackson 3 클래스가 든 `elasticore-springboot4-<version>-sources.jar`)와
   `elasticore-base-<version>-sources.jar` 의 `io/elasticore/runtime/**`, `io/elasticore/base/util/StringUtils.java`,
   `ModelTransList.java`. Apache-2.0 이므로 라이선스 고지를 남기세요.
2. 같은 매핑으로 바꾼 사본, **문자열 리터럴까지**: `GraphQlErrors` 와 `RequestErrors` 는 런타임 클래스를 문자열로 부릅니다.
   사본은 생성된 코드가 부르지 않는 두 패키지도 부릅니다 - `io.elasticore.springboot.autoconfigure`(자동 구성)와
   `io.elasticore.base.Version`(시작 배너) - 이것들도 옮기세요.
3. jar 가 가져오던 Spring 자동 구성: 그 jar 의
   `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` 는 `ElastiCoreAutoConfiguration`
   (포트, `DbmsService`, 트랜잭션 게이트웨이), `ElastiCoreLookupAutoConfiguration`, `ElastiCoreGraphQlAutoConfiguration`,
   `ElastiCoreMaskAutoConfiguration`, `ElastiCoreCryptoAutoConfiguration`, `ElastiCoreMyBatisAutoConfiguration` 을 적고 있습니다.
   애플리케이션이 쓰는 것을 복사하고, 새 이름으로 같은 경로의 자기 파일에 적으세요. 없으면 생성된 코드가 받는 빈(필드 암호화,
   lookup, GraphQL 스칼라, 포트)이 애플리케이션 시작 때 없습니다.
4. `META-INF/services/jakarta.validation.ConstraintValidator`: `Money`·`Quantity` 의 범위 검사
   (`ValueBoundValidators$MoneyDecimalMin` 등)를 새 이름으로. 없으면 money·quantity 필드의 `@min`/`@max` 가
   검사되지 않습니다.
5. 복사한 클래스가 쓰는, jar 가 함께 가져오던 라이브러리. elasticore-template-ddd(아래)에서는:
   `spring-boot-starter-webflux`(`HttpApiClient`: WebClient 와 reactor-netty), `commons-lang3`, `commons-jexl3` 3.0
   (`SqlPortGateway`), `reflections` 0.10.2(`PortServiceRegistrar`), `jnanoid` 2.0.0(`IdUtils`),
   `jackson-dataformat-xml`·`-yaml`, Lombok(`ModelTransList`).

> **보안.** `CurrentUser`, `TransformPermissionChecker`, `ForbiddenException` - 그리고 `AccessPolicy`, `NotSignedInException` -
> 은 생성된 접근 검사(`@access`, `@owner`)가 기대는 클래스입니다. 처음부터 새로 쓰지 말고 배포된 소스에서 시작하세요:
> 잘못 답하는 `CurrentUser`, 또는 에러 처리기가 200 으로 바꾸는 `ForbiddenException` 은
> DSL 이 닫은 모든 엔드포인트를 엽니다.

**업그레이드.** 새 ElastiCORE 가 생성하는 코드는 사본에 아직 없는 클래스·메서드·생성자를 부를 수 있습니다. 업그레이드한 뒤
`build/elasticore/runtime-classes.txt` 를 지난번 것과 비교하고, 새로 생겼거나 바뀐 클래스를 새 버전의 소스 jar 에서 가져오세요.
컴파일 오류가 아직 빠진 것을 알려 줍니다. 예를 들어 3.0.261128 부터 생성된 서비스는 쓰기가 거절되면
`entity.RefusedWrite`(JPA)나 `mybatis.RefusedWrite`(MyBatis)를 부릅니다: 이것들을 사본에 가져오고, MyBatis 는 사본의 클래스패스에
`mybatis-spring` 을 두세요 - jar 는 그것에 대해 컴파일만 했습니다.

`elasticore-template-ddd`(hexagonal Java, Spring Boot 3.3)에서 확인했습니다: 목록 38개, 런타임 클래스 140개 중 92개 복사
(목록과 그것이 쓰는 것). 클래스패스에 `io.elasticore` 아티팩트 없이 컴파일되고 테스트가 돌았습니다.

### Apache Ossie 시맨틱 모델 내보내기 (`ossie-export`)

[Apache Ossie](https://github.com/apache/ossie) (incubating) 는 분석·BI·AI 플랫폼 간에 시맨틱 메타데이터 -
dataset(테이블), field(컬럼), relationship(조인), metric(지표) - 를 교환하는 ASF 의 벤더 중립 표준입니다.
ElastiCORE blueprint 는 dataset 쪽이 요구하는 것을 이미 다 말하고 있으므로, 같은 내용을 두 번 선언하지 않고
내보냅니다. **core spec `0.3.0.dev0`** (`core-spec/spec.md`, `ossie-schema.json`) 기준입니다.
ElastiCORE 3.0.261106-rc11 까지는 `0.2.0.dev0` 을 씁니다. Ossie 는 0.2.0 을 릴리스하지 않고 `0.3.0.dev0` 으로 넘어갔고 스키마는 자기 버전만 받으므로, 그 릴리스들이 쓴 문서는 더 이상 검증을 통과하지 않습니다. 이후 릴리스로 다시 생성하면 `0.3.0.dev0` 으로 써집니다. Ossie 가 `0.3.0.dev0` 안에서 `custom_extensions` 를 `nonportable_extensions` 로 바꾸고 `data` 를 JSON 문자열이 아닌 객체로 바꿨으므로(apache/ossie#522), 그 뒤 릴리스는 `data` 를 객체로 씁니다 - `data` 를 JSON 문자열로 읽던 소비자는 이제 객체를 받습니다. 모든 문자열은 큰따옴표로 남아 `NO` 같은 코드도 문자열입니다. `0.3.0.dev0` 은 아직 바뀔 수 있는 버전이라, `0.3.0-incubating` 이 릴리스될 때까지 내보내기는 Ossie `main` 을 따릅니다.

켜는 방법 (둘 중 하나):

```gradle
elasticore {
    rules = ['ossie-export']          // 번들은 그대로, 내보내기만 추가
}
```

2.x 코드를 지키는 프로젝트(`output = 'v2'`, `./gradlew elcore`)도 같은 줄로 켭니다 - 이 규칙은 코드를 쓰지 않으므로
`output = 'v2'` 와 함께 써도 거절되지 않습니다.

```yaml
    publisher:
      rules: [hexagonal-springboot, ossie-export]   # env.yml: 번들과 함께 적기
```

`publisher.rules` 가 맵인 Kotlin 빌드에서는 `kt:` 아래에 둡니다. `ts:` 아래에만 두면 읽히지 않습니다("언어별 규칙 선택").

생성할 때마다 blueprint 루트에 `semantic_model.yml` 이 다시 만들어집니다 (프로젝트 전체가 **한 모델** -
도메인을 넘는 관계가 끊기지 않게).

모델 이름(`name`)은 도메인 이름을 `_` 로 이은 것입니다 (`billing_catalog_shop`). 도메인이 많으면 BI·AI 도구가 모델을
문장 같은 이름으로 보여 주므로, 이름을 정할 수 있습니다 - 적지 않으면 이전과 같은 이름입니다:

```gradle
elasticore {
    rules     = ['ossie-export']
    ossieName = 'acme_erp'            // -Delasticore.ossie.name=acme_erp (플러그인 없이)
}
```

이름은 영문·숫자·`_` 로 씁니다. 다른 글자는 `_` 로 바뀌고 생성할 때 `[ossie] model name 'acme-erp' is written as
acme_erp` 경고가 나옵니다. 바뀌는 것은 `name` 뿐이고 `description` 과 `nonportable_extensions` 의 `domains` 는 그대로
도메인을 적습니다.

Pet Store 의 일부:

```yaml
version: 0.3.0.dev0
name: petstore
datasets:
  - name: PurchaseOrder
    source: ps_purchase_order
    primary_key: [order_id]
    description: "주문"
    fields:
      - name: status
        expression:
          sql: "status"
        datatype: String
        ai_context: "Codes: PLC = Placed, SHP = Shipped, CAN = Cancelled"
      - name: total
        expression: { sql: "total" }
        datatype: Decimal
      - name: city                       # 임베디드 값(deliveryAddress)의 컬럼
        description: "deliveryAddress.city"
    nonportable_extensions:
      - vendor_name: ELASTICORE
        data: {"owner": "customerId", "access": {"read": "owner", ...},
               "states": {"status": {"initial": "PLACED", "ship": "PLACED -> SHIPPED", ...}},
               "omitted_columns": ["credit_card_number"]}
relationships:
  - name: PurchaseOrder_customer
    from: PurchaseOrder
    to: Customer
    from_columns: [customer_id]
    to_columns: [customer_id]
```

**DSL → Ossie 대응**

| DSL | Ossie | 비고 |
|---|---|---|
| 엔티티 (`@abstract`·`@embeddable` 제외) | `datasets[]` | `source` = 테이블 (`table.prefix` + `@table` 이름 또는 엔티티 이름) |
| `-- 라벨` | `description` | |
| `@id` 필드 (복합 키 포함) | `primary_key` | |
| `@unique`, `@Index(unique="true")` | `unique_keys` | 데이터셋 필드의 컬럼 이름으로 - `columnList` 의 속성 이름(`seatNo`)은 그 필드의 컬럼(`seat_no`, `@column` 이면 그 이름), 컬럼 이름은 대소문자와 상관없이 그 필드의 것(`@column(HALL_ID)` 이면 `HALL_ID`), 그 밖의 이름은 Hibernate 처럼(`seqCd` → `seq_cd`). 같은 키는 한 번. 내보내기에서 빠지는 컬럼(`@password`, `@writeonly`, `@sensitive`)이 든 키는 통째로 쓰지 않고 `[ossie]` 경고를 냅니다 - 나머지 컬럼만으로는 다른 키이고, 유일하지 않습니다 |
| 값 필드 | `fields[]` + `expression.sql`(컬럼) + `datatype` | 타입 대응은 DSL 가이드 "값 타입 한눈에" 표 |
| `@formula(sql)` | `expression` = 그 SQL | 계산 컬럼. 식이면 `expression.sql`, 서브쿼리(SELECT)가 들어 있으면 `nonportable_dialects` 의 `ANSI_SQL` 항목 하나 - 아래 "식의 형태" |
| `@extend(Parent)` 의 필드 | 자식 dataset 의 `fields` | 상속된 컬럼도 그 테이블에 있으므로 |
| `@Embedded` 값 객체 | 그 컬럼들 (`deliveryAddress.city`) | `@embedded(prefix)` 면 `prefix_city` |
| enum 필드 | `datatype: String` + `ai_context: "Codes: PLC = Placed, ..."`, 그리고 확장에 데이터로: `{"enumeration": "OrderStatus", "codes": {"PLC": "Placed", ...}}`. 언어별 라벨 컬럼(`label_en`, DSL 가이드 "enumeration 의 다른 언어 라벨")이 있으면 `ai_context` 에 `PLC = Placed (ja: 注文済み, ko: 주문됨)`, `codes` 옆에 `"code_labels": {"PLC": {"ja": "注文済み", "ko": "주문됨"}, ...}` | 테이블에는 코드만 있으므로 뜻을 함께 - 사람에게는 문장, 프로그램에게는 객체 |
| 다른 엔티티 참조 | `relationships[]` + 조인 컬럼 필드 | 실제 조인 컬럼 (`referenceColumn: short` 면 `customer_id`) |
| `@password`, `@writeonly` | **내보내지 않음** | 애플리케이션도 읽어 주지 않는 값. `omitted_columns` 에 기록 |
| `@sensitive` | **내보내지 않음** | 애플리케이션은 읽지만, 모델을 보고 쿼리를 쓰는 BI·AI 도구에는 내놓지 않을 값 (이메일, 로그인 제공자의 계정 id, API 키). `omitted_columns` 에 기록하고, 모델의 `ai_context` 가 그런 컬럼을 뺐다고 알림. `@Embedded` 값 객체에 붙이면 그 컬럼 전부. 참조에 붙이면 조인 컬럼과 그 relationship (따로 있는 `customerId` 필드는 그 필드의 표시대로). `@sensitive` 필드로 조인하는 참조도 relationship 으로 내보내지 않고 경고. 그 필드를 읽는 지표는 dataset 에 없는 컬럼을 읽는 지표처럼 거절. `@id` (키와 그 키로 오는 relationship 에 컬럼이 필요)와 컬렉션(자기 컬럼이 없음)에서는 경고하고 무시. 그 밖에는 바뀌는 것이 없음: DTO, 응답, 접근 규칙, DDL, Kotlin/TypeScript 출력은 붙이지 않았을 때와 같음 |
| `states:`, `@access`, `@owner`, `@event` | `nonportable_extensions` (`ELASTICORE`) | Ossie 에 해당 어휘가 없음 |
| 엔티티의 행 필터: `@jpa:Where(clause = "...")`, `@jpa:SQLRestriction("...")` | dataset `nonportable_extensions` 의 `row_filter`(적은 절 그대로) + `description` 끝의 `(rows only where: ...)` | Ossie 에는 dataset 의 행 필터가 없어 `source` 는 테이블 그대로. 엔티티 자신의 것만, `Where` 보다 `SQLRestriction`. `@abstract` 부모의 것은 경고하고 내보내지 않음: Hibernate 는 부모가 `@MappedSuperclass` 가 아니라 엔티티로 쓰였을 때만 자식에 적용한다. 그 dataset 의 지표는 `nonportable_extensions` 에 `dataset_row_filter: true` |
| `@compute`, `@snapshot`, `money`/`quantity` | 필드의 `nonportable_extensions` | 파생 규칙과 값 타입 |
| `metrics:` 의 지표 | 엔티티 하나: 그 dataset 의 `metrics[]`. 두 엔티티 이상의 지표를 계산: 모델의 `metrics[]` (`expression.sql`, `datatype`, `description`) | 선언한 것만. 문법은 DSL 가이드 "업무 지표". 아래 "지표가 들어가는 곳" |
| `@terms(…)` (엔티티·필드·지표) | `ai_context.synonyms` | 업무 용어 |

**식의 형태**: Ossie 의 `expression` 은 최상위 `sql` 과 `nonportable_dialects` 목록 중 하나 이상을 가집니다. 최상위 `sql` 은
이식 가능한 형태로, 스펙이 의미를 정의한 유일한 dialect 인 `OSSIE_SQL_2026` 으로 씁니다
(`core-spec/expression_language.md` - 컬럼 참조, 산술·비교·논리 연산, `CASE WHEN`, 집계, `COALESCE`·`NULLIF`·`CAST`
같은 함수). 둘 다 있으면 `sql` 이 우선합니다. `nonportable_dialects` 의 dialect 이름은 자유 문자열이라 `ANSI_SQL` 같은 항목은 소비자가
**무시해도 됩니다**. 그래서 컬럼 이름인 필드 식과 `metrics:` 에서 만든 지표 식은 모두 최상위 `sql` 로 내보냅니다.
`@formula` 는 식에 따라 갈립니다:

```yaml
# @formula("unit_price * quantity") - 그 언어 안의 식
expression:
  sql: "unit_price * quantity"

# @formula("(select count(*) from ...)") - 서브쿼리
expression:
  nonportable_dialects:
    - dialect: ANSI_SQL
      expression: "(select count(*) from ...)"
```

서브쿼리는 그 언어로 쓸 수 없으므로(스펙 "Not Supported in Expressions": SELECT/FROM/JOIN, 서브쿼리, CTE) 최상위 `sql`
없이 `ANSI_SQL` 항목 하나만 내보냅니다 - 읽는 쪽이 그 SQL 을 이해하면 쓰고, 아니면 건너뜁니다. `@formula` 필드는
`nonportable_extensions` 에 `"formula": "database"` 가 붙어 데이터베이스가 계산하는 컬럼임을 알립니다.
3.0.261027-rc2 까지는 모든 식을 `dialects` 목록으로 내보냈습니다(이식 가능한 식은 `dialect: OSSIE_SQL_2026`). Ossie 가 최상위
`sql` 을 이식 가능한 형태로 정한 뒤(apache/ossie #617) 지금 형태로 바뀌었습니다 - 식의 내용은 같습니다. 3.0.261203 까지 목록 이름은 `dialects` 였고, Ossie 가 `nonportable_dialects` 로 바꿨습니다(apache/ossie #817).

**지표가 들어가는 곳**: Ossie 는 지표에 범위를 둡니다(스펙 "Metric Scoping"). 집계가 모두 엔티티 하나를 읽는 지표는 - 그 엔티티의
지표끼리 계산한 `averageOrder: revenue / orderCount` 도 - 그 엔티티의 dataset 에 속합니다. dataset 의 `metrics` 에 쓰이고,
dataset 의 필드를 dataset 이름 없이 부르며(`PurchaseOrder.total` 이 아니라 `total`), 읽는 쪽은 `PurchaseOrder.revenue` 로 부릅니다.
관계형 인터페이스(Layer 2)는 이것을 그 dataset 의 measure 로 보여 줍니다. 두 엔티티 이상의 지표를 계산하는 지표만 dataset 을 넘나듭니다.
이것은 모델의 `metrics` 에 남아 필드를 dataset 이름과 함께 부르고, 두 도메인이 같이 쓰는 이름에는 전처럼 도메인이 앞에 붙습니다:

```yaml
datasets:
  - name: PurchaseOrder
    ...
    metrics:
      - name: revenue
        expression:
          sql: "SUM(CASE WHEN status <> 'CAN' THEN total END)"
        datatype: Decimal
metrics:
  - name: ordersPerCustomer          # orderCount / customerCount: 두 엔티티 (Pet Store 에는 없음)
    expression:
      sql: "CAST((COUNT(CASE WHEN PurchaseOrder.status <> 'CAN' THEN 1 END)) AS DECIMAL(38, 10)) / NULLIF((COUNT(CASE WHEN Customer.role = 'U' THEN 1 END)), 0)"
```

dataset 의 필드와 지표는 대소문자 구분 없이 이름 하나를 같이 씁니다. dataset 의 필드와 같은 이름(`total`, `Status`)이거나 다른 도메인이 이미
넣은 지표와 같은 이름인 지표는 이름을 바꾸지 않고 경고 후 빠집니다:
`[ossie] [petstore] metric total: PurchaseOrder has a field total, and a dataset's fields and metrics share one set of names - rename the metric; it is left out.`
dataset 의 지표 이름 앞에는 도메인을 붙이지 않습니다.
ElastiCORE 3.0.261106-rc11 까지는 모든 지표를 모델의 `metrics` 에 씁니다. 지표를 이름으로 부르는 쪽은 업그레이드 때 바뀝니다: `revenue` 가 이제 `PurchaseOrder.revenue` 입니다.

**내보내지 않는 것**: 선언하지 않은 지표 - 엔티티 필드에서 매출 공식을 지어내는 것은 추측을 내보내는 일입니다.
`is_time` 은 쓰지 않습니다 - 스펙이 `datatype`(Date/Time/DateTime/DateTimeTz)
에서 기본값을 정하고, 그 답이 이 모델의 답입니다.

**검증**: `elasticore-sample-petstore` 와 `elasticore-template-ddd` 의 `SemanticModelTest` 가 내보낸 모든
테이블·컬럼·기본 키·조인 컬럼이 실제 DB 에 있는지 빌드마다 확인합니다. 두 파일을 Ossie 의 `ossie-schema.json` 으로
검증한 결과는 오류 0 이었고 (2026-10-03), 최상위 `sql` 로 바꾼 뒤 Ossie 의 `validation/validate.py` 로 두 파일과
서브쿼리 `@formula` 형태를 검증한 결과도 통과였습니다 (2026-10-28) - 둘 다 직접 실행, 빌드 테스트에는 없음. 이전 출력(`semantic_model:` 배열, `expression` 없음, `money` → String, enum·임베디드 컬럼
누락, 2.x 식 조인 컬럼, 비밀번호 컬럼 포함)은 스펙에 맞지 않았습니다 - 3.0.260925 에서 고쳤습니다.

내보내기 실패는 빌드가 아니라 내보내기만 저하시킵니다. schema.yml 과 같은 성격의 사이드카로, 항상
재생성되며 손으로 편집하지 않습니다. 스펙이 아직 `dev` 버전이라 바뀔 수 있습니다.

### 플러그인 없이 실행하기 (수동 구성)

**`publisher.rules`는 규칙엔진이 읽습니다. 규칙엔진은 `@ElastiCore` 애노테이션
프로세서와 별개의 진입점이고, 일반 빌드는 이 설정을 보지 않습니다.** 번들을
적어두기만 하면 파일은 설정된 것처럼 보이고, 빌드는 그것을 무시하며, 아무 경고도
나오지 않습니다 — 가능한 세 상태 중 가장 나쁜 것입니다.

**플러그인이 이 태스크를 자동으로 등록하므로, 플러그인을 적용했다면 이 절은
필요 없습니다.** 플러그인을 쓸 수 없는 환경(사내 저장소 접근 불가 등)에서만
수동으로 구성하십시오:

```gradle
task elcore3(type: JavaExec) {
    group = 'elasticore'
    classpath = configurations.annotationProcessor
    mainClass = 'io.elasticore.base.model.pub.rules.verify.RulesGenRunner'
    systemProperty 'elasticore.base.path', "$projectDir"
    systemProperty 'elasticore.rules.v3', 'true'
}
```

```bash
./gradlew elcore3 && ./gradlew build
```

> **애플리케이션 클래스에 `@ElastiCore`를 붙이지 마세요.** 두 경로는 같은 파일을
> 서로 다른 규칙으로 생성하므로, 번들을 쓰는 프로젝트는 태스크만 사용합니다.
> `elasticore-template-ddd` 모듈이 정확히 이 구성이며 — `@ElastiCore`가
> 한 군데도 없습니다.

도메인 초기화 마법사는 레이어드가 아닌 아키텍처를 선택하면 이 태스크를 그대로
출력합니다.

### 생성해보기 (이 저장소의 샘플 모듈에서)

```bash
./gradlew elcore3                 # 프로젝트의 설정대로 (아무것도 없으면 3.0 코드 - 정리 모드)
./gradlew elcore3 -Pv3            # 정리 모드 (3.0 코드)
./gradlew elcore3 -Pv2            # 호환 모드 (2.x와 동일한 출력)
./gradlew elcore3 -Pkt            # Kotlin (src/main/kotlin 에 .kt)
./gradlew elcore3 -Pts            # TypeScript (src/main/ts 에 .ts) - 플러그인에서는 elcore3ts, 빌드와 함께는 typescriptClient = true
./gradlew elcore3 -Pdomain=shop   # 도메인 한정
./gradlew elcore3 -Pforce         # 수정된 파일도 덮어쓰기
```

> **언어와 규칙 선택은 서로 다른 스위치입니다.**
> env.yml의 `publisher.rules`는 *어떤 규칙을 쓸지*만 정하고,
> *어느 트리에 어떤 확장자로 쓸지*와 *어느 스켈레톤을 쓸지*는 `-Pkt`가 정합니다.
> `publisher.rules: [jpa-springboot-kt]`만 적어서는 `.kt` 파일이 나오지 않습니다.

> `elasticore-template`의 생성 소스는 **골든 파일**입니다. 이 모듈은 `output = 'v2'` 라
> `elcore3` 도 호환 모드로 씁니다. `-Pv3`/`-Pforce`로 덮어썼다면 되돌리세요.

### DSL 저장, 실행 중인 애플리케이션에 반영 (`gradle -t`)

개발 중에는 저장한 DSL 파일이 JVM 을 멈추지 않고 실행 중인 애플리케이션에 반영됩니다. 연속 Gradle 빌드가
재생성과 컴파일을 하고, Spring Boot DevTools 가 새 클래스로 애플리케이션 컨텍스트를 다시 띄웁니다.
DSL 은 바뀌지 않습니다. 터미널 두 개와 설정 두 개입니다.

```groovy
// build.gradle - DevTools 는 bootRun 의 클래스패스에만 있고 jar 에는 들어가지 않습니다
dependencies {
    developmentOnly 'org.springframework.boot:spring-boot-devtools'
}
```

```yaml
# application-dev.yml (bootRun 에 --spring.profiles.active=dev) - 빌드가 모두 쓰인 뒤 한 번만 재시작
spring:
  devtools:
    restart:
      additional-paths: build/elasticore/reload
      trigger-file: .reloadtrigger
```

```bash
./gradlew -t classes    # 터미널 1: blueprint 파일을 저장할 때마다 재생성하고 컴파일
./gradlew bootRun --args=--spring.profiles.active=dev   # 터미널 2: 애플리케이션
```

- 플러그인은 blueprint 파일을 `elcore3`(그리고 `elcore`, `elcore3ts`)의 입력으로 선언합니다. 그래서 연속 빌드가
  저장에 반응하고, 컴파일이 안 된 저장 뒤에도 반응합니다. 생성이 그 안에 쓰는 파일(`schema.yml`,
  `semantic_model.yml`, `_resource/`)은 감시하지 않습니다. `generateBeforeCompile = false` 면 `-t elcore3 classes`.
- `classes` 뒤에 `elcoreReloadTrigger` 가 붙습니다. 어느 모듈이든 클래스나 리소스가 바뀌면(blueprint 에 복사된
  가이드 `blueprint/*.md` 는 빼고 - 애플리케이션이 읽지 않습니다) 모든 모듈의
  `build/elasticore/reload/.reloadtrigger` 를 갱신합니다. 트리거 파일이 없으면 DevTools 가 컴파일러가 아직 쓰는
  도중에 재시작해서, 반쯤 된 빌드로 뜰 수 있습니다(`required a bean ... that could not be found`). 두 설정은
  Gradle 로 띄우는 프로필에만 두세요. 이 설정이 있으면 DevTools 는 이 파일이 바뀔 때만 재시작합니다.
- DSL 에 실수가 있으면 빌드가 DSL 경고를 보여 주고 실패합니다. 애플리케이션은 마지막으로 성공한 버전을
  계속 제공하고, 빌드가 되는 다음 저장에서 다시 뜹니다.
- IDE 에서 저장한 직접 작성 코드도 같은 연속 빌드가 컴파일하고, 같은 방식으로 애플리케이션을 다시 띄웁니다.
- 테이블 변경은 애플리케이션의 스키마 설정을 따릅니다. `ddl-auto: create-drop` 이면 재시작할 때마다 개발 DB 를
  다시 만듭니다.
- 이 저장소의 pet store(엔티티 16개, 생성 파일 약 175개)에서 잰 값: 저장부터 새 필드가 응답에 나오기까지
  약 12초, 그중 컨텍스트 재시작이 3~4초입니다(처음 기동은 18~23초).
  작은 프로젝트는 더 짧습니다.

### CI 에서 점검 (`elcoreValidate`)

`./gradlew elcoreValidate` 는 설정된 빌드를 그대로 돌리되 `build/elasticore/validate.md` 말고는 **아무것도 쓰지 않습니다**
(2.x 의 `elcore -Pmode=valid` 에 해당하는 3.0 규칙 엔진의 점검). CI 에서 `build` 앞에 둡니다:

```bash
./gradlew elcoreValidate          # 아래 경우에 실패 (exit 1)
./gradlew elcoreValidate -Pstrict # DSL 경고도 실패
```

| 발견 | 결과 |
|---|---|
| 모델 점검 실패, 생성 실패, 아직 쓰지 않은 Flyway 마이그레이션 | 실패 |
| DSL 이 내용을 바꿀 생성 파일, 바뀔 DDL 스키마 | 실패 - `elcore3` 를 돌리고 커밋 |
| DSL 이 더는 만들지 않는 생성 파일 | 실패 - `elcore3` 를 돌리고 커밋 |
| 충돌 표시가 남은 파일 (`<<<<<<< yours`) | 실패 |
| 직접 고쳤고 빌드가 그대로 두는 파일 | 통과, 목록에 표시 |
| DSL 경고 | 통과, 개수 표시 (`-Pstrict` 면 실패) |
| 헤더도 없고 `.elasticore/generated-base.zip` 에 기준도 없는 파일 | 통과, 점검하지 못한 파일로 표시 |

- 빌드가 쓸 파일이 없을 때는 생성 소스를 git 에 두는 프로젝트(그중 하나라도 있는 프로젝트)에서만 실패합니다.
  빌드할 때 생성하는 프로젝트(`.gitignore`)는 DSL 과, DDL 처럼 커밋하는 생성 파일을
  점검합니다.
- `.elasticore/generated-base.zip` 는 생성 파일과 함께 커밋합니다: 없으면 빌드가 그 파일들을 사용자 것으로 보고, 이 점검도 그렇습니다.
- TypeScript 클라이언트는 `-Pts` 로 점검합니다. `-Pdomain` 은 거절합니다: 프로젝트 전체를 읽습니다. 빌드가 쓸 마이그레이션(`ddl.migration`)이 있으면 실패하고, 쓰지는 않습니다.
- 점검하지 않는 것: `schema.yml`, 컨텍스트 맵, Ossie 모델. `output = 'v2'` 면 2.x 자체 점검(`elcore -Pmode=valid`)을 돌립니다.

---

## 10. 체크리스트

### 새 규칙을 추가할 때

- [ ] `@Rule(value = ...)` id가 유일한가
- [ ] `target`이 맞는가
- [ ] `order`/`phase`가 의도한 시점인가 (셸 규칙은 `TAIL`)
- [ ] 문자열을 이어붙이지 않았는가
- [ ] 언어 분기가 없는가 — 필요하면 `Syntax`에 추가
- [ ] `RuleCatalog.standard()`에 등록하고 번들에 넣었는가
- [ ] 위 3가지 검증을 통과하는가

### 새 아티팩트를 추가할 때

- [ ] `.tmpl` 스켈레톤 (필요한 템플릿 세트마다)
- [ ] 규칙 클래스 — 결정은 `base/`, 파일 셸은 `lang/<언어>/`
- [ ] `RuleCatalog`에 등록 + 번들
- [ ] `RulesGenRunner`에 emit 추가 (`ArtifactTarget`)

### 새 아티팩트 종류를 추가할 때 (확장점)

러너는 새 파일 종류의 이름을 배우지 않습니다. 룰셋이 스스로 선언합니다.

| 대상 | 인터페이스 | 답하는 것 |
|---|---|---|
| 엔티티마다 하나 | `ArtifactContributor` | `artifactsFor(EntitySpec)` |
| 도메인마다 하나 | `DomainArtifactContributor` | `artifactsFor(DomainSpec)` |

```java
public List<ContributedArtifact> artifactsFor(EntitySpec e) {
    if (!e.aggregateRoot()) return Collections.emptyList();   // 조건은 코드입니다

    return Collections.singletonList(
            ContributedArtifact.of("event", "event", e.getName() + "PlacedEvent")
                    .orNamespace("entity"));                  // 대체 네임스페이스
}
```

지켜야 할 것:

- **`orNamespace(...)` 를 주세요.** 새 아티팩트는 새 자리와 함께 오는데, 기존
  `env.yml` 은 그 키가 생기기 전에 쓰였습니다. 대체가 없으면 프로젝트가
  네임스페이스를 먼저 고쳐야 하거나 `null` 패키지가 나옵니다.
- **한 target 으로 여러 개를 선언할 수 있습니다.** 그럴 때 규칙은
  `SourceCode.artifactName()` 으로 지금 무엇을 쓰는지 압니다. 이걸 읽지 않으면
  전부 같은 내용이 나오고 마지막 것만 남습니다.
- **조건은 코드입니다.** 적용되지 않으면 빈 목록을 답하세요. 조건 언어는 없습니다 —
  spec 이 이미 말할 수 있는 것을 두 번 표현하게 될 뿐입니다.
- **언어를 가정하지 마세요.** 파일이 놓일 트리와 확장자는 실행이 정합니다. 규칙은
  `requireSyntaxAnyOf(...)` 로 자기가 쓸 수 있는 언어를 말하고, 나머지는 러너의
  일입니다.
- **스켈레톤은 언어마다 필요합니다.** `v3/<target>.tmpl` 과 `kt/<target>.tmpl` 이
  없으면 그 언어에서는 실패합니다 — 조용히 Java 를 쓰는 대신에.

### 새 언어를 추가할 때

- [ ] `Syntax`에 항목 추가
- [ ] `SourceCode.TemplateSet`에 항목 추가
- [ ] `resources/elasticore-template/<언어>/` 스켈레톤
- [ ] `lang/<언어>/` 파일 셸 규칙 (결정 규칙은 `base/`에서 그대로 공유)
- [ ] 번들 등록
- [ ] **생성물을 실제로 컴파일하는 검증 모듈** —
      `elasticore-template-kt`가 그 예입니다. 문자열 비교만으로는
      "그 언어처럼 보이지만 컴파일 안 되는" 출력을 잡지 못합니다

---

## 11. 패키지 구조

```
pub/rules/
    Rule.java, CodeRules.java, RuleEngine.java, RuleCatalog.java, RulesConfig.java
    EntitySpec, FieldSpec, DomainSpec, EnumSpec, ProtoServiceSpec
    SourceCode, FieldCode, AnnoCode, Syntax, Formatted
    base/          # 언어 중립 규칙 + 공유 헬퍼
    lang/java/     # Java 파일 셸
    lang/kotlin/   # Kotlin 파일 셸
    verify/        # elcoreRulesCheck, elcore3 실행기
```

**새 언어를 추가할 때 다시 써야 하는 것은 파일 셸뿐입니다.**
어떤 필드에 무엇이 붙는지 결정하는 규칙은 `base/`에서 그대로 공유됩니다.
