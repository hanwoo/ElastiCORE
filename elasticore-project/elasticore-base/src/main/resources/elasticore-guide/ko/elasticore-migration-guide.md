# ElastiCORE 마이그레이션 가이드: 2.x → 3.0, 그리고 3.0 → 3.1

3.0 이 생성한 프로젝트를 3.1 로 올린다면 바로 아래 "3.0 → 3.1" 에서 시작합니다. 2.x 프로젝트는 그 뒤의 "요약: 고칠 것이
없습니다" 에서 시작합니다: 거기서부터는 전부 2.x → 3.0 이야기입니다.

## 3.0 → 3.1

3.1 은 `3.1.0`, `3.1.1`, ... 로 번호를 붙입니다(3.0 은 `3.0.YYMMDD` 그대로). 3.0 프로젝트를 3.1 로 올리면 아래 자리들에서
생성되는 것이 바뀝니다. 각 항목은 누구에게 해당하는지, 무엇이 보이는지, 무엇을 할지, 그리고 설정이나 DSL 표기로 3.0 의
동작을 유지할 수 있으면 그 방법을 적습니다. 빌드나 클라이언트를 깨뜨릴 가능성이 큰 것부터 차례로 놓았습니다.

### 체크리스트 (Checklist)

1. **버전.** 플러그인과 모든 ElastiCORE 라이브러리를 같은 3.1 버전으로 올립니다: `id 'io.elasticore' version '3.1.0'`,
   `io.elasticore:elasticore-base`, 그리고 `elasticore-springboot3` 또는 `elasticore-springboot4`. 생성 코드는 같은 버전의
   런타임 클래스를 부르므로, 옛 런타임으로는 컴파일되지 않습니다.
2. **점검.** `./gradlew elcoreMigrationCheck` 는 다음 빌드를 아무것도 쓰지 않고 돌려
   `build/elasticore/migration-check.md` 를 씁니다. 3.0 이 생성한 프로젝트라면 그 안의 "Changes 3.1 makes in this project"
   절이 아래 항목들이 이 프로젝트에서 찾은 것을 항목 제목(영문)과 함께 나열하고, 그 뒤의 절들은 2.x 때처럼 충돌, 개발자의
   것으로 남는 파일, 지워지는 파일을 나열합니다. 점검은 DDL 단계를 돌리지 않고 `orm.xml`(`mapping: xml`)도 쓰지
   않습니다. 그 단계가 쓰는 파일(`db/schema-<db>.sql`, `META-INF/orm.xml`)은 지워지는 파일이 아니라 "Not checked"
   절에 나옵니다. 항목은 모델에서 나오므로, 이미 3.1 로 빌드한 프로젝트에도 다시
   나옵니다. 한 번 처리했으면 더 할 것은 없습니다. 점검은 Java 프로젝트를 읽습니다. Kotlin 프로젝트는
   `./gradlew elcoreValidate` 가 빌드가 바꿀 파일을 나열합니다.
3. **빌드.** `./gradlew build`. 컴파일되지 않는 것(첫 항목)을 고치고, `CONFLICT` 를 하나씩 풀고, `KEPT` 줄이 가리키는 것을
   손으로 옮깁니다. "DSL no longer read since 3.1" 아래의 알림은 빌드를 실패시키지 않습니다.
4. **테스트.** 테스트를 돌리고 클라이언트에서 API 를 불러 봅니다. 소스를 `.elasticore/generated-base.zip` 과 함께 커밋합니다.

### html 필드: clean·plain 메서드 (html fields: the clean and plain methods)

**누구:** `html` 필드가 있는 엔티티(#217). **보이는 것:** CoreService 에 필드마다 `@safe`·`@plain` 이 말하는 일을 하는 한 쌍이
생깁니다 - `protected String cleanContent(Post row, String html)` 와, `@plain` 이 사본을 가리키면
`plainContent` (Kotlin: `protected open fun cleanContent(row: Post, html: String?): String?`). 서비스는 요청(또는 명령)이 행을
바꾼 뒤, 그 필드가 바뀐 경우에만 정리합니다: 바뀌지 않은 필드는 다시 정리하지 않습니다.
엔티티의 `cleanHtml()` 은 그것을 부르는 개발자 코드를 위해 남습니다.
**할 일:** `XxxService`(`XxxCoreService` 를 상속)에 같은 이름의 메서드가 이미 있을 수 있습니다:
- 매개변수는 같고(`Post`, `String`) 반환 타입이 다르거나, 접근이 더 좁거나(package-private, `private`), `static` 이거나
  검사 예외를 `throws` 하면: 컴파일되지 않습니다 - 이름을 바꾸세요(Kotlin 에서는 `html: String` 도 `String?` 처럼 부딪힙니다);
- 매개변수가 같고 `protected` 또는 `public` 이며 `String` 을 반환하면: 오버라이드가 되어 이제 정리를 맡습니다 - 그 용도일
  때만 두세요. Kotlin 에서는 `override` 가 있어야 하고, 없으면 컴파일되지 않습니다;
- 매개변수가 다르면: 오버로드라 컴파일됩니다. 정리처럼 읽히면 이름을 바꾸세요.
필드가 `html` 이 되기 전에 저장된 값은 바뀌기 전까지 다시 정리하지 않습니다. 마크업을 원하는 대로 다루려면 이 쌍을
오버라이드합니다(애너테이션 가이드 "html / @safe / @plain"). **3.0 의 동작:** 설정은 없습니다. 이 쌍이 3.0 이 하던 일을 하고,
바뀌지 않은 필드를 다시 정리하지 않는 것에도 설정은 없습니다.

### JPA 의 @OneToOne(mappedBy): 반대편 컬럼 (@OneToOne(mappedBy) under JPA: the inverse column)

**누구:** JPA 코드(Java·Kotlin, 모든 아키텍처)에
`customer: Customer @OneToOne(mappedBy="vipProfile")` 같은 줄이 있는 경우(#407). **보이는 것:** 그쪽은 반대편입니다 -
자기 컬럼 없이 `@OneToOne(mappedBy = "vipProfile")`. 프로젝트 DDL(`db/schema-*.sql`)에서 반대편 테이블의
컬럼(`shop_vip_profile.customer_customer_id`), 그 외래 키, 그 유니크 인덱스가 빠지고, 매퍼는 그쪽의 DTO 키를 더 쓰지
않습니다(`VipProfileDTO.customerCustomerId` 는 읽기만 합니다). 관계는 소유 쪽의
컬럼(`shop_customer.vip_profile_profile_id`)입니다. 3.0 에는 컬럼이 둘 있었고, JPA 는 그것을 별개의 관계 둘로 매핑했습니다.
**할 일:** 반대편 컬럼만 채워진 곳(`VipProfile.customer` 나 그 DTO 키로 이은 쌍)은 그 컬럼을 지우기 전에 소유 쪽으로
복사합니다. 생성된 Flyway 마이그레이션은 스스로 지우지 않습니다: 검토할 변경 사이에
`DROP COLUMN` 을 주석으로 나열합니다.

```sql
-- H2, PostgreSQL, Oracle
UPDATE shop_customer c SET vip_profile_profile_id = (SELECT v.profile_id FROM shop_vip_profile v WHERE v.customer_customer_id = c.customer_id) WHERE c.vip_profile_profile_id IS NULL AND EXISTS (SELECT 1 FROM shop_vip_profile v WHERE v.customer_customer_id = c.customer_id);
-- SQL Server
UPDATE c SET vip_profile_profile_id = v.profile_id FROM shop_customer c JOIN shop_vip_profile v ON v.customer_customer_id = c.customer_id WHERE c.vip_profile_profile_id IS NULL;
```

그다음 그 컬럼의 외래 키, 유니크 인덱스, 컬럼을 지웁니다. `NOT NULL` 로 만든 컬럼(필드가 필수 `!` 였던 경우)은 지우거나
NULL 을 허용하기 전까지 새 행을 모두 거절합니다. 반대편 DTO 키로 쌍을 잇던 클라이언트는 대신
소유 쪽 키를 보냅니다. **3.0 의 동작:** 3.0 코드에는 없습니다(2.x 호환 출력 `output = 'v2'` 는
컬럼 둘을 유지합니다). 되돌아오는 to-one 필드를 가리키지 않는 `mappedBy` 는 DSL 경고이고, 그 필드는 자기 컬럼을 유지합니다.

### 레이어드 states: 명령과 읽기 전용 필드 (Layered states: commands and read-only fields)

**누구:** `states:` 와 서비스(`@expose` 또는 `@service`)가 있는 레이어드 엔티티(JPA, MyBatis, MongoDB; Java, Kotlin)
(#320). 3.0 은 초기 상태만 썼습니다. **보이는 것:** 전이마다 CoreService 에 `ship(id)` 가 생깁니다 - 행을 읽고
(404), `@access` 를 검사하고, 상태를 검사하고(409 `state.<Entity>.<field>.ship`), 전이하고, `@stamp` 시각을 넣고, 서비스가
오버라이드할 수 있는 빈 `onShip(entity)` 를 부르고, 저장합니다 - API 에는 `POST /{id}/ship` 이 생깁니다(GraphQL 이 켜져
있으면 GraphQL 뮤테이션, TypeScript 클라이언트에는 `canShip`/`ship`). `delete:` 는 삭제 전에 검사합니다(409 `state.<Entity>.<field>.delete`).
상태 필드와 `@stamp` 필드는 요청에서 읽기 전용입니다: 그것을 보내는 수정은 아무것도 바꾸지 않습니다.
쓰지 않는 것(경고가 알립니다): 명령이 매개변수를 받는 전이, 서비스가 없는 엔티티, `@readonly` 엔티티,
복합 키.
**할 일:** 수정으로 상태를 바꾸던 클라이언트는 대신 명령을 부릅니다. `delete:` 가 나열하지 않은 상태에서의 삭제는
거절됩니다. **3.0 의 동작:** 설정은 없습니다 - `states:` 를 적는 것이 선택입니다. `states:` 를 빼면 그 엔티티는
초기 상태도 받지 않습니다.

### 홀더를 읽는 사람에게 실리는 중첩 행 (Nested rows for the holder's readers)

**누구:** 다른 엔티티의 행 전체를 싣는 DTO(`product: Product @ManyToOne @dtype(ProductDTO)`)가 있는 3.0 코드(모든 모드, 언어,
아키텍처)로, 그 엔티티를 누구나 읽을 수는 없지만 홀더를 읽는 사람은 모두 읽을 수 있는 경우
(#321) - 둘 다 `read=MANAGER` 로 읽는 `Coverage` 와 그 `Product`. **보이는 것:** 단건 조회, 검색, 내보내기가 그 행을
답합니다(3.0 은 뺐습니다). TypeScript 타입과 정렬 경로에도 생깁니다. 생성, 수정, 명령, `me()`, 로그인은
그것을 `null` 로 답하고, 생성·수정에 보낸 행은 참조된 엔티티를 쓰지 않습니다. 식별자는 그대로입니다.
**할 일:** 클라이언트가 그 필드를 받아들이는지 확인합니다. **3.0 의 동작:** 도메인의 `env.yml` 에
`config: nestedRows: public` (도메인 전체). 3.0 에서 `nestedRows: readers` 를 적은 도메인은 바뀌는 것이 없고 그 줄을 빼도 됩니다.

### 검색 DTO 의 속성 (Search DTO properties)

**누구:** 검색 DTO 가 엔티티나 파일의 순서에 기대던 프로젝트(#376): 같은 `@extend` 부모를 둔 `@expose` 엔티티와
`@service` 엔티티, 또는 `@expose` 인 X 를 위해 DSL 에 적은 `@searchable(entity=X)` DTO.
**보이는 것:** `@expose` 형제보다 먼저 만들어지던 검색 DTO 는 부모의 필드를 얻습니다(매퍼의 `toSpec`,
TypeScript 타입); DSL 에 적고 X 의 것보다 뒤에 만들어지던 검색 DTO 는 자기 `@search` 가 없는 X 의 고유 필드를
잃습니다. 잃은 속성을 아직 보내는 요청은 거절되지 않습니다: 그 속성은 무시되므로 검색이 더 많은 행을 찾습니다.
**할 일 / 3.0 의 동작:** 고유 필드를 남기려면 엔티티에서 그 필드에 `@search` 를 줍니다(`price: int @search(eq)`).
부모의 필드를 빼려면 부모에서 `@searchBypass` 를 붙입니다(그러면 그 부모를 상속하는 엔티티의 모든 검색 DTO 에서,
`@expose` 의 것까지 빠집니다). 점검은 속성이 `.elasticore/generated-base.zip` 과 다른
검색 DTO 를 하나씩 나열합니다.

### MyBatis·MongoDB 의 단어 검색 (Words search under MyBatis and MongoDB)

**누구:** 검색 DTO 필드에 `@search(words: ...)` 가 있는 `mode: mybatis` 또는 `mode: mongo`
(`keyword: string(50) @search(words: name, description, category.name)`) (#410). **보이는 것:** 3.0 은 경고와 함께 조건을
빼서 검색창이 모든 행에 맞았습니다. 3.1 은 JPA 코드처럼 검색합니다 - 모든 단어가 경로 중 하나에 있어야 하고,
대소문자를 무시합니다(MyBatis 는 `LIKE`, MongoDB 는 정규식). 그 속성을 보내는 검색은 이제 좁혀집니다.
모드가 닿지 못하는 경로(MyBatis: 조인한 행의 관계나 컬렉션 행의 관계, MongoDB: 참조를 거치는 경로)는 DSL 경고이고
빠집니다. 남는 경로가 없으면 검색창이 아무것도 좁히지 않는다는 DSL 경고가 나옵니다. JPA 에서는 `@dtype` 으로 싣는 관계를
거치는 경로도 이제 검색합니다. **할 일:** 검색창을 쓰는 화면을 확인합니다.
**3.0 의 동작:** 설정은 없습니다.

### 철자가 틀린 애너테이션과 @relation (Misspelled annotations and @relation)

**누구:** ElastiCORE 가 읽지 않는 `@` 뒤의 단어가 있는 모델(#399), 또는 옛 가이드에서 복사한
`@relation(mappedBy=...)` (#403). **보이는 것:** DSL 경고 - `Category.description: @requird is not an annotation ElastiCORE reads - did
you mean @required?`, `@relation` 에는 `did you mean @OneToMany(mappedBy=...)?` (또는 `@OneToOne`). 생성되는 것은
바뀌지 않고 빌드도 계속되지만, `elcoreValidate -Pstrict` 는 이것으로 실패합니다.
**할 일:** 철자를 고칩니다 - 그러면 애너테이션이 적용되므로 생성 코드가 바뀝니다(`@required` 는 `NOT NULL`
컬럼과 `@NotNull`). `@relation` 은 한 번도 읽힌 적이 없습니다: 뜻한 것을 적거나(매핑이 바뀝니다 - 위의 `@OneToOne`
항목), 지금 생성되는 대로 두려면 지웁니다. **3.0 의 동작:** 개발자의 규칙 셋이 읽는 자기 단어는
도메인의 `env.yml` 이 `annotations:` 아래에 선언하면 경고하지 않습니다.

### 제거된 DSL: domainService, processManager, @specification (Removed DSL: domainService, processManager, @specification)

**누구:** `domainService:`, `processManager:`, `@specification` 또는 `namespace.processManager` 가 있는
ddd·헥사고날 프로젝트(#370). **보이는 것:** 어느 것도 생성되지 않습니다. 빌드는 통과하고, 각각에 대해
`[elcore3] DSL no longer read since 3.1 - remove it (a notice: -Pstrict does not count it):` 아래에 쓸 코드를 알려 주는 알림을
하나씩 출력합니다. 3.0 이 그것들을 위해 생성한 클래스 중 코드가 아직 쓰거나 상속하는 것은 남고(`... still uses it - kept`),
고친 것은 개발자의 것이 되며(`... it is yours now; delete it, or move what you wrote.`, 한 번만), 쓰이지 않고 고치지 않은 것은 지워집니다.
`src/main/ts/XxxSpecifications.ts` 는 개발자에게 넘겨집니다.
**할 일:** 대체 코드를 쓰고, 선언과 `namespace.processManager` 를 지웁니다(`namespace.domainService` 는
남깁니다). 남은 클래스는 아무도 쓰지 않게 된 뒤의 빌드에서 지워집니다. 도메인 서비스는 `domain.service` 패키지의
`@Service` 로 생성자에서 리포지토리 포트를 받습니다. 명세는 개발자 클래스의 static
`Predicate<Order> highValue()` 입니다. 프로세스 매니저는 리스너입니다 - 그 베이스가 하던 것을 옮겨 적습니다:

```java
@Component
public class LoyaltyListener {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)   // 핸들러가 쓰기를 할 때
    public void on(OrderPlaced event) { ... }
}
```

`fallbackExecution` 이 없으면 트랜잭션 밖에서 발행된 이벤트는 버려집니다. `REQUIRES_NEW` 가 없으면 커밋 뒤의 쓰기가
끝난 트랜잭션에 합류해 커밋되지 않습니다. 호출자의 트랜잭션 안에서 돌려면 평범한 `@EventListener` 를 씁니다.

### 루트 blueprint/env.yml (The root blueprint/env.yml)

**누구:** `src/main/resources/blueprint/env.yml` 이 있는 프로젝트(#248). 3.0 은 그 파일을 읽지 않았습니다. **보이는 것:** 그 키들이
그 폴더의 모든 도메인에 적용됩니다(각 도메인의 `env.yml` 이 우선). 빌드는
`[ElastiCORE] blueprint/env.yml: N settings inherited by M domains` 를 출력하고, `-PlistRules` 는 그 설정에 `*` 를 붙입니다.
거기 적은 `domainName` 과 `enable` 은 경고하고 무시합니다. **할 일:** 남아 있던 파일이라면 지우거나
옮깁니다. **3.0 의 동작:** 파일이 없으면 모든 도메인을 전처럼 읽습니다(`elasticore-env-guide.md` 1-1).

### fieldErrors: values 와 라벨 (fieldErrors: values and labels)

**누구:** `fieldErrors` 로 400 을 답하는 모든 3.0 애플리케이션(#398). **보이는 것:** 각 항목에 제약이 선언한 것인
`values` 가 생깁니다(`"values": {"max": 50}`). `{0}` 으로 쓴 개발자의 메시지(`Size.keyword={0}: up to {1}
characters`)는 속성 이름 대신 응답 언어의 필드 라벨을 말합니다. 매개변수 제약의 기본 메시지는
요청 언어로 나옵니다. TypeScript `ApiError` 에 `fieldValues` 가 생깁니다.
`<Domain>ApiErrors` 는 한 번만 생성됩니다: 고친 적 없는 것은 변경과 함께 다시 쓰이고, 고친 것은 핸들러마다 한 줄
변경(`elasticore-rule-guide.md`, 400 필드 검증)을 옮기기 전까지 `values` 없이 답합니다.
**3.0 의 동작:** `field`, `code`, `message` 를 읽는 클라이언트는 영향이 없습니다. `{0}` 에 속성 이름을 남기려면
메시지에서 Spring 방식으로 필드 이름을 정하거나(`keyword=keyword`), `spring.messages.use-code-as-default-message=true` 를 둡니다.

### TypeScript 클라이언트: XxxColumns (TypeScript client: XxxColumns)

**누구:** 코드와 라벨 말고도 컬럼이 있는 열거형의 TypeScript 클라이언트(#397). **보이는 것:** 그 열거형의 `.ts` 에
그 컬럼들을 값별로 담은 `XxxColumns` 가 생깁니다(`NotificationKindColumns[NotificationKind.COMMENT].mutable`).
이미 있던 것은 바뀌지 않습니다. 컬럼의 타입이 아닌 값은 `null` 이 되고 DSL 경고가 나옵니다. **할 일:** 없습니다. 화면에서
손으로 유지하던 목록은 이것을 읽게 바꿀 수 있습니다(`elasticore-dsl-guide.md`, "5. Enumeration 정의").

### 작은 변경 (Smaller changes)

- MyBatis·MongoDB: `@expose` 가 끌어낸 검색 조건 중 그 모드가 적용할 수 없는 것은 경고 없이 빠집니다. 생성 파일은
  같습니다(#408).
- MongoDB: 빌드를 멈추던 반대편 일대일(`card: Card @OneToOne(mappedBy="holder")`)이 있는 모델이 이제 빌드됩니다.
  반대편의 id(`cardCardId`)를 보내는 검색은 400 으로 거절됩니다(#422).
- 계약 테스트(`testCode: contract`): 레이어드 생명주기 전이에 `@access` 케이스가 생깁니다(#409). 새 행과 함께 보내는 멤버는
  자기가 참조하는 엔티티마다 만든 행을 싣고, 다른 엔티티를 위해 만든 행은 그 엔티티의 `@invariant` 를 통과합니다
  (#422). 그렇게 만든 행을 애플리케이션이 거절하면, 지원 클래스의 `new<Entity>Row()` 가 행을 만드는 법을 정합니다.
- `@Mask` 옵션(`DIGITS(head, tail)`, `PARTS`, `ALL`, `using`, `scope = MaskScope.LIST`, #355·#392)은 새것이고
  선택입니다: `@Mask(MaskType.X)` 만 쓰는 프로젝트는 같은 파일을 생성하고 같은 JSON 을 답합니다. 개발자의 것으로 둔
  계약 테스트 지원 클래스에는 `LIST` 필드용 `assertExportedMasked` 가 없으니 `build/elasticore/contract/` 에서
  가져와 더합니다. 그 전까지 실행은 그 엔티티의 내보내기 테스트를 빼고 그렇게 알립니다.

---

## 요약: 고칠 것이 없습니다

라이브러리 버전만 올리면 됩니다. `env.yml` 도 `build.gradle` 도 모델 파일도
그대로 두십시오.

```gradle
- implementation      'io.elasticore:elasticore-base:2.2.260703'
+ implementation      'io.elasticore:elasticore-base:3.0.261203'
```

**생성되는 소스 코드는 바뀌지 않습니다** - 2.x 의 결함을 고친 몇 곳만 다르고, 그 목록은
`elasticore-history.md` 에 있습니다. 2.x 처럼 손으로 쓴 `elcore` 태스크나 `@ElastiCore` 로
생성하는 프로젝트는 2.x 생성기를 그대로 부르므로, 3.0 의 새 기능(DDD, 헥사고날, Kotlin,
TypeScript)은 선언해야 켜집니다.

이 약속은 2.2(2.2.260703 이후)에서 올릴 때의 것입니다. 2.0.x·2.1.x 에서 올리면, 그 뒤의 어느 생성기로든 -
3.0 의 `output = 'v2'`, 손으로 쓴 태스크, 2.2 의 마지막 판 - 첫 빌드가 아래 "2.0·2.1 에서 올릴 때" 의 파일들을 한 번
다시 씁니다: 2.2 가 바꾼 것들로, `elasticore-history.md` 가 아니라 2.2 의 이력에 적혀 있습니다. 3.0 이 그 목록에 더하는 것은
없으므로, 그 첫 빌드의 diff 는 그 목록이 전부입니다.

### Gradle 플러그인(`id 'io.elasticore'`)으로 옮긴다면: `output = 'v2'`

3.0.261028-rc3 부터 플러그인은 **아무것도 선언하지 않으면 3.0 코드**(레이어드 Java 의 v3 번들)를
생성합니다. 2.x 코드를 그대로 유지하려면 한 줄을 적습니다:

```gradle
elasticore {
    output = 'v2'      // 2.x 생성기가 쓰던 코드 그대로. 빌드가 2.x 생성기(elcore)를 부릅니다
}
```

적지 않고 빌드하면, 생성기가 2.x 가 만든 소스(첫 줄 `//ecd:..._V2.x`)나 2.x 호환으로 돌았던 마지막 실행의 기록
(`build/elasticore/server.mode`)을 찾아 **아무 소스도 쓰지 않고 멈춥니다** - 버전만 올렸는데 소스 수백 개가 다시 쓰이고 검색·거절 응답·접근 검사의 동작이 바뀌는
일을 막기 위해서입니다. 메시지대로 `output = 'v2'`(유지) 나 `output = 'v3'`(3.0 코드로 이동) 중 하나를
적으면 됩니다. 한 번만 실행할 때는 `-Pv2` / `-Pv3` 도 됩니다. 도메인의 `env.yml` 이
`publisher.rules: [jpa-springboot]` 를 적고 있으면(3.0.261028-rc3 전의 초기화 마법사가 레이어드 Java 에
적던 값) 그 프로젝트도 2.x 코드를 유지합니다.

3.0 코드로 옮기면 달라지는 동작은 아래 "3.0 기능을 쓰고 싶다면" 과 `elasticore-history.md` 에 있고, 손볼 코드는
그 안의 "2.x 코드에서 옮길 때 손볼 것" 에 있습니다.

`output = 'v3'` 로 옮기는 첫 빌드는 2.x 가 생성해 **손으로 고친** 파일도 3.0 코드에 병합합니다: 그 파일들의 2.x 원본을
메모리에서 다시 만들어(`[elcore3] upgrade : ...`) 첫 줄 `//ecd:` 의 해시와 같은 것을 기준으로 고친 내용을 남깁니다.
고치지 않은 파일은 3.0 코드로 새로 쓰이고, 기준을 확인할 수 없는 파일은 전처럼 건너뛰고 알립니다. 이 첫 빌드는 모든
도메인을 한 번에 합니다(`-Pdomain` 이면 아무것도 쓰지 않고 멈춥니다) - 이 빌드에서 생긴
`.elasticore/generated-base.zip` 를 생성 파일과 함께 커밋하세요(`elasticore-env-guide.md` 9-2). 한 번만 생성하는 파일(확장 서비스·
컨트롤러)은 개발자의 것이라, 3.0 의 변경이 고친 줄과 겹치면 충돌 표시 없이 그대로 두고 손으로 옮길 것을 경고합니다.
3.0 이 더 만들지 않는 생성 파일은 지워지지만, 남는 소스가 아직 쓰는 것은 남기고 어느 파일이 쓰는지 알립니다
(`... is no longer generated, but ... still uses it - kept`) - 아래 표의 "서비스·리포지토리" 를 보십시오.
애플리케이션 클래스에 `@ElastiCore` 를 붙여 생성하던 프로젝트는 옮길 때 그것을 지웁니다(`annotationProcessor` 의
elasticore-base 도) - 남겨 두면 컴파일할 때마다 2.x 생성기가 2.x 코드를 다시 써서 3.0 코드와 섞이고, 병합은 그것을
개발자의 편집으로 받습니다.
레이어드 Java 의 v3 번들(`jpa-springboot-v3`)은 2.x 번들에 없는 규칙을 더 씁니다 - `@access`·`@owner` 접근 검사
(`jpa-service-access`), 오류 코드가 있는 거절 응답(`spring-api-errors`), 서버가 정하는 필드의 쓰기 보호
(`jpa-write-guard`). 검색에서는 `like` 가 대소문자를 무시하고 `gt`·`gte` 같은 키워드가 기호와 같아집니다. `@fetchjoin` 연관은 2.x 처럼 페이지
검색에서 루트와 함께 가져옵니다(3.0.261029-rc4 부터 - 그 전의 v3 서비스는 가져오지 않았습니다).

### 근거

3.0 개발 기간 전체에 대해 샘플 프로젝트의 생성 소스를 비교했습니다:

```
2.2.260703 → 3.0.260829   생성 도메인 소스 변화: 0개
```

수정된 파일이 몇 개 보이지만 전부 `_V2.2` 스탬프로, 3.0 이전에 샘플 모델에
엔티티를 추가하면서 생긴 것입니다. 또한 현재 코드로 재생성해도 커밋된
트리와 차이가 없습니다.

### 2.0·2.1 에서 올릴 때

2.2 판이 아래 출력을 바꿨습니다. 3.0 의 `output = 'v2'` 는 2.2 의 마지막 판이 쓰는 것을 쓰므로, 2.0.x·2.1.x 로 생성한
프로젝트는 3.0 의 첫 빌드에서 이 변경을 한 번 봅니다. 내용이 바뀐 파일만 다시 쓰이고, 다른 파일은 한 바이트도
바뀌지 않습니다.

| 무엇이 | 2.0·2.1 출력 | 2.2 와 3.0 (`output = 'v2'`) | 부터 | 할 일 |
|---|---|---|---|---|
| 사용자 메서드가 없는 리포지토리 | `import <dto>.*;` 와 `import <enums>.*;` | import 하지 않음 | 2.2.260415 | 리포지토리의 보호 블록 안 코드가 DTO 나 enum 을 쓰면 그 블록에서 import 합니다 |
| `XxxRepositoryHelper` | `import <dto>.*;` | import 하지 않음 | 2.2.260415 | 위와 같음 |
| `@extend` 의 부모가 다른 도메인에 있는 엔티티 | `extends com.x.common.entity.Parent` | `import com.x.common.entity.Parent;` 와 `extends Parent` | 2.2.260415 | 없음 |
| DTO 에 자동으로 더해지는 중첩 관계 필드(`customerCustomerId` 옆의 `CustomerDTO customer`) | `@Schema(description = "...")` | `accessMode = Schema.AccessMode.READ_ONLY` 가 더해짐 | 2.2.260703 | 없음: OpenAPI 문서만 바뀌고 JSON 은 그대로입니다 |
| DSL 검사: 필드보다 긴 enum 값, 애노테이션 뒤의 `!`(`@onetomany!`), 기본 타입에 붙은 관계 애노테이션, 없는 타입이나 `@fk` 대상 | 검사하지 않음 | `DSL_WARN`, 그리고 `elcore` - 따라서 플러그인 빌드 - 가 **실패** | 2.2.260415 | 메시지가 가리키는 모델 줄을 고칩니다 |
| 첫 줄 `//ecd:..._V1.0` | `_V1.0` (2026-03-01 전에 빌드된 모든 생성기) | `_V<major.minor>`, 내용이 바뀐 파일에만 씀 | - | 없음: `_V1.0` 이 남은 파일은 바뀌지 않은 것입니다 |

---

## 그래도 달라지는 것 (전부 버그 수정)

### 1. `schema.yml` 의 위치와 인코딩

| | 2.x | 3.0 |
|---|---|---|
| 위치 | 저장소 루트 (모듈 것은 갱신 안 됨) | 자기 blueprint 옆 |
| 인코딩 | 플랫폼 기본값 (한글 Windows = MS949) | UTF-8 |

**할 일**: 저장소 루트에 있던 옛 `schema.yml` 은 더 이상 갱신되지 않으므로
삭제하십시오. 한글 라벨이 깨져 있었다면 이제 정상입니다.

### 2. 생성 코드가 모델을 가진 모듈에 놓입니다

일부 구성에서 생성 코드가 저장소 루트로 새어 나가던 문제가 고쳐졌습니다.

**할 일**: 저장소 루트에 정체를 알 수 없는 생성 파일 묶음이 있다면 그것이
이 문제입니다. 삭제하십시오. 정상 위치에 다시 생성됩니다.

### 3. `DTOUtils.getMetaInfo(Class)` → `getMetaInfo(Class<T>)`

IDE 가 생성된 컨트롤러의 호출부에 raw type 경고를 표시하던 문제입니다.

**할 일**: 없습니다. 시그니처 서술자
(`(Ljava/lang/Class;)Ljava/util/Map;`)가 동일하여 재컴파일 없이 기존
바이너리가 그대로 동작합니다.

### 4. 3.0 이 더한 DSL 검증은 2.2 모델에 반응하지 않습니다

**3.0 이 추가한** `DSL_WARN` 은 `@root`, `commands:` 같은 DDD 번들의 문법에만
적용되므로, 2.2 에서 통과하던 모델은 3.0 에서도 통과하고 `-Pmode=valid` CI 가 갑자기
실패하지 않습니다. 2.0·2.1 모델에는 2.2.260415 가 더한 검사가 처음 적용되고, 하나라도 걸리면 `elcore` 가 실패합니다(위 "2.0·2.1 에서 올릴 때"). 3.0 코드(`elcore3`)로 옮기면, 필드보다 긴 enum 값은 3.0.261119 다음 판부터 거기서도 빌드를 멈춥니다(그 전에는 경고).

### 5. `supportAI` 가 제거되었습니다

`supportAI: true` 도메인은 Spring AI 도구 없이 서비스가 생성되고, 생성할 때 경고가 출력됩니다.
**할 일**: `env.yml` 에서 이 줄을 빼고, 2.x 가 생성한 `XxxService` 에 남은 `@Tool` 메서드를 지우세요
(`elasticore-env-guide.md` 3장).

---

## 3.0 기능을 쓰고 싶다면 (선택)

여기서부터는 **원할 때만** 하십시오. 손으로 쓴 2.x 태스크나 `output = 'v2'` 로는 계속 2.x 동작입니다.

### 무엇이 생기나

| 번들 | 내용 |
|---|---|
| `jpa-springboot` | 2.x 와 같은 코드 (`output = 'v2'` 와 같음) |
| `jpa-springboot-v3` | 레이어드 Java 의 3.0 코드 - 플러그인의 기본값 (3.0.261028-rc3 부터) |
| `ddd-springboot` | 집합체 경계, 불변식, 도메인 이벤트, 값 객체 |
| `hexagonal-springboot` | 위 + 인바운드 포트, 헥사고날 패키지 배치 |
| `*-kt` | 위 셋의 Kotlin 판 |
| `ts-model` | 브라우저용 DTO, enum, 타입 있는 REST 클라이언트 |

### 켜는 법

도메인의 `env.yml`:

```yaml
elasticore:
  config:
    publisher:
      rules: [ddd-springboot]
```

**주의: 이 설정은 규칙엔진이 읽습니다.** 규칙엔진은 `@ElastiCore` 애노테이션
프로세서와 별개의 진입점이고, 일반 빌드는 이 설정을 보지 않습니다. 실행
방법은 `elasticore-rule-guide.md` 의 "내 프로젝트에서 규칙엔진 실행하기" 를
보십시오.

**검색의 `like` 가 대소문자를 무시합니다.** v3 번들(2.x 코드를 유지하는 레이어드 Java 제외 - 플러그인의 기본값,
헥사고날·DDD, `-Pv3`, 모든 Kotlin 빌드)에서 문자열 필드의 `@search(like)` 는 `%__%` 처럼 대소문자를 무시하는 포함 검색입니다. 2.x 처럼
구분하려면 `@search(%_%)` 로 바꿉니다. 비교는 `lower(컬럼)` 으로 하므로, 포함 검색을 `pg_trgm` 같은 인덱스로
받치고 있었다면 그 인덱스를 `lower(컬럼)` 에 다시 만드십시오.

**`@fetchjoin`·`table.autoJoin` 은 v3 번들에서도 2.x 처럼 동작합니다(3.0.261029-rc4 부터).** CoreService 에
`withJoinFetches()` 가 생성되고, 페이지 검색(`findBySearch`)이 그 연관을 루트와 함께 가져옵니다(LEFT JOIN FETCH, count
쿼리 제외). 확장 서비스에서 `withJoinFetches()` 를 부르는 코드도 컴파일됩니다. v3 에서는 그 연관이 있는 엔티티에만
생성되고(2.x 는 모든 CoreService 에 - 아래 표), 페이지 검색 밖(`findAll`, `listBySearch`)에는 적용되지 않습니다.
3.0.261028-rc3 까지의 v3 서비스는 가져오지 않아 연관을 행마다 따로 읽었고(N+1), 생성할 때 경고만 냈습니다.

### 2.x 가 생성한 프로젝트를 3.0 코드로 옮기는 순서

1. **지금 그대로 빌드.** `elasticore { output = 'v2' }`(또는 2.x 태스크)를 유지하고 `./gradlew build`: 출발점이
   컴파일되고 테스트가 통과합니다. 커밋해 둡니다 - 아래 단계는 이 상태와 비교합니다.
2. **옮기기 전에 점검** (3.0.261113-rc13 부터): `./gradlew elcoreMigrationCheck` 는 첫 3.0 빌드를 아무것도 쓰지 않고
   돌립니다 - 소스도, 삭제도, `.elasticore/generated-base.zip` 도 없이 - 그리고 `build/elasticore/migration-check.md` 를 씁니다:
   - 빌드가 지우거나 더 이상 쓰지 않을 생성 파일 중 직접 쓴 코드가 쓰는 것 (리포지토리의 `helper.getXxx()`
     포함) - 그 엔티티에 먼저 `@repository`(또는 `@service`·`@expose`)를 적습니다;
   - 고친 파일 중 충돌할 것, 그대로 둘 것, 2.x 코드로 남을 것(base 확인 안 됨);
   - 더 써 넣은 파일에서 병합이 빼 버릴 import.
   DSL 을 고치고, 첫 절에 남는 것이 없을 때까지 점검을 다시 돌립니다.
3. **옮기기.** `elasticore { output = 'v3' }` 와 `./gradlew compileJava`. 출력되는 상태는 점검이 출력한 것과
   같습니다. `CONFLICT` 를 하나씩 풀고, `KEPT` 줄이 말하는 것을 옮긴 뒤, 아래 표대로 고칩니다.
4. **테스트.** 테스트를 돌리고 API 를 불러 봅니다: 동작이 달라지는 것은 표에 있습니다(저장 전 검증, 행 단위
   삭제, 대소문자를 무시하는 `like`). `.elasticore/generated-base.zip` 를 소스와 함께 커밋합니다 - 다음 빌드가 그것과 병합합니다.

### 2.x 코드에서 옮길 때 손볼 것

2.x 가 생성한 코드(또는 `output = 'v2'`)를 쓰던 프로젝트가 v3 번들로 옮기면, 아래 차이가 컴파일이나 테스트에서
드러납니다. 도메인 9개짜리 프로젝트를 옮기며 실제로 걸린 것들입니다.

| 무엇이 | 2.x 코드 | v3 코드 | 할 일 |
|---|---|---|---|
| 서비스·리포지토리가 생기는 엔티티 | 키가 있으면 `XxxRepository`, `@template`·`@searchable` DTO 가 있으면 `XxxCoreService`·`XxxService`·컨트롤러까지 (`@service`·`@expose` 없이도) | `@expose`(컨트롤러까지), `@service`(컨트롤러 없이), `@repository`(리포지토리와 `helper.getXxx()` 만, 3.0.261113-rc13 부터) 를 적은 엔티티만 | 그 엔티티의 줄에 `@expose` 를 적습니다(2.x 처럼 컨트롤러까지 - 고치지 않은 컨트롤러는 3.0 것으로 바뀝니다). 직접 쓴 코드가 `helper.getXxx()` 로만 읽고 쓰는 엔티티는 `@repository` - 서비스·API 없음. 아무것도 적지 않으면 그 엔티티의 2.x 서비스·리포지토리는 쓰는 곳이 없어질 때 지워집니다 |
| env.yml 에 `table.prefix: el_` 이 있고 `@table(note)` 를 쓴 엔티티 | `@table` 이름 앞에 접두어: `el_note` (`@table(el_def)` 는 `el_el_def`) | 3.0.261116-rc16 부터 같음. 3.0.261115-rc15 까지의 v3 는 `@table` 이름만 썼음(`note`): 실행 중 `relation "note" does not exist` | 할 일 없음. 그 버전 때문에 `@table` 을 접두어까지 넣어 고쳤다면(`@table(el_note)`) 되돌립니다(`@table(note)`). 접두어로 시작하는 `@table` 과 그 테이블 이름(`el_el_...`, 2.x DB 라면 맞는 이름)은 `elcoreMigrationCheck` 가 알려 주고, 빌드는 경고하지 않습니다 |
| `clob`·`blob`, 또는 손으로 넣은 `@Lob` | `clob` 은 매핑되지 않음(`text` 를 씀) | 3.0.261116-rc16 부터 행 안의 긴 문자열·바이트(PostgreSQL text·bytea). 3.0.261115-rc15 까지는 `@Lob`: PostgreSQL 은 값을 따로 두고 컬럼에 번호(oid)만 남기며, `ddl-auto: validate` 는 `text` 컬럼을 거절 | PostgreSQL 에서 `String` 에 손으로 넣은 `@Lob` 은 지우고, 그동안 쓰인 행은 text 컬럼으로 옮깁니다(`lo_get(oid)`) |
| 키를 받는 엔티티 생성자 | `new Order(id)` | 없음 (기본 생성자만) | 연관에 넣을 참조는 `repository.getReferenceById(id)`, 테스트 데이터는 기본 생성자와 setter 로 만듭니다 |
| 키가 있는 `@abstract` 엔티티 | 추상 `@Entity` (키가 없을 때만 `@MappedSuperclass`). 서비스가 있으면 매퍼의 `new X()` 가 컴파일되지 않음 | `@MappedSuperclass`: 테이블이 없고, 그 리포지토리는 시작되지 않음 ("Not a managed type") | 다형성으로 읽는 루트라면 `@abstract(entity)` 로 적으세요. `@jpa:Inheritance` 가 유지되고 생성은 없습니다 |
| 직접 더 써 넣은(병합되는) 파일의 코드가 2.x 와일드카드 import(`import ...dto.*;`)로 클래스를 쓰는 경우 | 와일드카드 | 생성 코드가 클래스를 하나씩 import | 3.0.261113-rc13 부터는 할 일 없음: 남겨 둔 2.x 와일드카드는 생성 코드가 그 패키지에서 import 하는 동안 병합이 남깁니다. 그 전에는 지워져 코드가 컴파일되지 않았습니다(`cannot find symbol`) - 그 import 를 직접 넣습니다. 남은 와일드카드 둘이 같은 이름의 클래스를 가지면 모호해지니 그 클래스를 이름으로 import 합니다 |
| 보호 블록(`// !----` ~ `// ----!`) 안 코드가 쓰는 import | `jakarta.persistence.*`·`java.util.*` 같은 `*` import 덕에 컴파일됨 | 생성 코드가 쓰는 것만 import | 블록이 쓰는 import 를 `package` 아래의 보호 블록에 적습니다 (`elasticore-dev-guide.md` 의 "사용자 코드 보존 블록"). 3.0.261114-rc14 부터 `elcoreMigrationCheck` 가 블록에 필요할 수 있는 import 를 보고서("Imports the build would take out of your files")에 적고 `elcore3` 가 경고합니다 |
| `@fetchjoin`·`table.autoJoin` | `withJoinFetches()` 로 페이지 검색에서 루트와 함께 가져옴 | 같음 - 3.0.261029-rc4 부터 (3.0.261028-rc3 까지의 v3 는 가져오지 않았음, 위) | 없음. rc3 까지의 v3 로 옮기며 `JoinSpec.fetchJoin()` 으로 대신 쓴 쿼리는 그대로 동작합니다 |
| CoreService 의 `withJoinFetches()` | 모든 CoreService 에 - 가져올 연관이 없으면 아무 조건도 더하지 않는 빈 Specification | 가져올 연관(`@fetchjoin`·`table.autoJoin`)이 있는 엔티티에만 | 연관이 없는 엔티티의 확장 서비스가 부르면 컴파일되지 않습니다. 2.x 에서도 아무것도 하지 않던 호출이므로 `.and(withJoinFetches())` 를 지웁니다 |
| `@writeonly`·`@nooutput` 값 | 엔티티 → DTO 로 복사 (JSON 응답에서만 빠짐) | 복사하지 않음 | 서버 코드에서 그 값이 필요하면 엔티티에서 읽습니다 |
| CoreService `save(dto)` | 키가 이미 있으면 그 행을 덮어씀 | 먼저 Bean Validation (`ConstraintViolationException`), 키가 이미 있으면 `DuplicateKeyException` | 있는 행은 `update(dto)` 로 바꿉니다 |
| CoreService `update(dto)` | 검증 없음 | 먼저 Bean Validation (기본은 보낸 값만) - 없는 키보다 검증 오류가 먼저 납니다 | |
| CoreService `delete(searchDTO)` | 조건으로 한 번에 지움 (bulk DELETE) | 찾은 행을 하나씩 지움 - 엔티티 리스너와 cascade 가 동작합니다 | |
| CoreService `updateBySpecification` | 한 번의 bulk UPDATE | 행마다 읽어 매퍼로 바꾸고 저장 - 버전·감사 필드·`beforeSave` 가 적용됩니다 | |

2.x 가 생성한 서비스 테스트(`*ServiceTest`)는 2.x CoreService 가 부르는 리포지토리 메서드를 mock 으로 고정해 두었습니다.
v3 CoreService 는 다른 메서드를 부르므로(`deleteById` 는 `findById` 후 `delete`, `delete(searchDTO)` 는 `findAll` 후
`delete`) 그 테스트는 맞지 않습니다 - 새 호출에 맞춰 고치거나 지웁니다(`testCode: "true"` 는 v3 Java 코드에는 테스트를 생성하지 않습니다).

### 되돌리는 법

`publisher.rules` 줄을 지우면 됩니다. 플러그인을 쓰는 레이어드 Java 프로젝트가 2.x 코드로 돌아가려면
`elasticore { output = 'v2' }` 를 적습니다. 그 외에 되돌릴 것은 없습니다 - 다만 병합이 켜진 기본값에서 3.0 코드의 생성
파일에는 첫 줄 `//ecd:` 가 없어서, 2.x 생성기는 그 파일들을(컨트롤러·확장 서비스까지) 2.x 코드로 덮어씁니다. 그 안에서
고친 내용은 git 에서 옮겨 오십시오.

---

## Spring Boot 4로 올리기 (3.0만)

ElastiCORE 3.0은 Spring Boot 4.0을 지원합니다(2.2는 Spring Boot 3까지).
런타임 의존성을 `elasticore-springboot3` -> `elasticore-springboot4`로 바꾸고 Boot 플러그인을 4.x로 올리면,
ElastiCORE가 Boot 버전을 읽어 enum과 outbox를 Jackson 3에 맞게 생성합니다.
자세한 절차와 직접 고칠 것은 `elasticore-env-guide.md` 3-1장.

---

## 자주 나오는 질문

**Q. 한 번에 전부 바꿔야 하나요?**
아니요. `publisher.rules` 는 도메인별 설정입니다. 도메인 하나만 DDD 로
바꾸고 나머지는 그대로 둘 수 있습니다.

**Q. 멀티 모듈에서도 되나요?**
됩니다. `elasticore.modules` 시스템 프로퍼티는 두 진입점 모두 지원하며,
`module://` 크로스 모듈 네임스페이스 리다이렉트도 그대로입니다.

**Q. 생성 코드를 손으로 고쳐둔 파일이 있는데요?**
고친 내용은 남습니다. `output = 'v2'` 는 2.x 와 같습니다: 내용 해시로 수정을 감지하여 건드리지 않고,
`// Initially generated by ElastiCORE; no longer managed` 표시가 있는 파일은 처음 생성 이후 다시 쓰이지 않습니다.
3.0 코드(`output = 'v3'`)는 고친 파일도 DSL 을 따라갑니다: 고친 내용을 남긴 채 DSL 의 변경을 병합하고, 표시가 있는
파일(컨트롤러, 확장 서비스 ...)은 손대기 전에는 다시 생성되고, 고친 뒤에는 고친 줄과 겹치지 않는 변경만 받습니다
(겹치면 그대로 두고 경고). 2.x 에서 고친 파일은 첫 빌드가 넘겨받습니다 - 첫 줄 `//ecd:` 의 해시로 원래 생성본을
확인할 수 있는 파일만, 나머지는 전처럼 건너뜁니다(위 "`output = 'v2'`" 절, `elasticore-env-guide.md` 9-2).

**Q. 롤백하려면?**
2.x 코드를 유지해 온 프로젝트(`output = 'v2'`, 손으로 쓴 2.x 태스크)는 버전을 되돌리면 됩니다. 3.0 이 남긴 상태가
없습니다 — 단, 위 1·2번에서 삭제한 옛 파일들은 2.x 로 돌아가면 다시 잘못된 위치에 생성됩니다.
3.0 코드로 옮긴 프로젝트(`output = 'v3'`, 플러그인의 기본값)는 버전만 되돌리지 마십시오. 병합이 켜진 기본값에서 3.0 이 쓴
생성 파일에는 첫 줄 `//ecd:` 가 없어서, 2.x 생성기는 그 파일들을 고친 것으로 보지 않고 2.x 코드로 덮어씁니다 - 그 안에서
고친 내용은 사라집니다. 컨트롤러·확장 서비스처럼 `// Initially generated by ElastiCORE` 표시가 있는 파일도 같습니다(2.x 는
그 표시를 첫 줄 `//ecd:` 아래에서만 찾습니다). 3.0 만 만든 파일은 지워지지 않고 남고, `.elasticore/generated-base.zip` 는 2.x 가 읽지
않습니다. 옮기기 전 커밋으로 소스를 되돌린 뒤 버전을 내리십시오. (`elasticore { merge = false }` 로 생성해 온 프로젝트는
파일에 `//ecd:` 가 있어, 2.x 도 고친 파일을 건너뜁니다.)

**Q. 플러그인과 런타임 라이브러리의 버전이 같아야 하나요?**
네. `id 'io.elasticore'` 와 `elasticore-springboot3`(또는 `-springboot4`)를 함께 올리세요: 플러그인의 버전이 생성기의 버전이고,
그것이 생성하는 코드는 그 버전의 런타임 클래스를 부릅니다 - 3.0.261124 부터 `SortCheck`, 3.0.261128 부터 `RefusedWrite`.
옛 런타임으로는 컴파일되지 않습니다.

**Q. ElastiCORE 라이브러리의 SBOM 이 있나요?**
네, 3.0.261127 부터. 배포하는 아티팩트마다 - `elasticore-base`, 두 런타임 라이브러리, Gradle 플러그인 - CycloneDX SBOM(런타임
의존성의 버전, purl, 해시, 라이선스, 공급자)이 있고 jar 처럼 서명되어 있습니다: Maven Central 에서 각 jar 옆의
`<artifactId>-<version>-cyclonedx.json`(서명은 `.asc`)으로, 그리고 각 GitHub 릴리스의 첨부 파일로 받습니다. 고객이나 보안 검토에는
이 파일을 주세요; GitHub 자체의 SPDX 내보내기에는 해시와 공급자가 없습니다. 생성 코드와 jar 는 바뀌지 않았습니다.
