// cactus is built with ACCELERATE_NEW_LAPACK, whose $NEWLAPACK symbols only exist on iOS 16.4+.
// Each one cactus imports must be forwarded here to its legacy (same ABI) equivalent.
#include <Accelerate/Accelerate.h>

#define NEW_LAPACK(name) __asm("_" #name "$NEWLAPACK") __attribute__((weak, visibility("hidden")))

void cactus_sgemm(enum CBLAS_ORDER order, enum CBLAS_TRANSPOSE transA, enum CBLAS_TRANSPOSE transB,
                  int m, int n, int k, float alpha, const float *a, int lda, const float *b,
                  int ldb, float beta, float *c, int ldc) NEW_LAPACK(cblas_sgemm);

void cactus_sgemv(enum CBLAS_ORDER order, enum CBLAS_TRANSPOSE transA, int m, int n, float alpha,
                  const float *a, int lda, const float *x, int incX, float beta, float *y,
                  int incY) NEW_LAPACK(cblas_sgemv);

void cactus_sgemm(enum CBLAS_ORDER order, enum CBLAS_TRANSPOSE transA, enum CBLAS_TRANSPOSE transB,
                  int m, int n, int k, float alpha, const float *a, int lda, const float *b,
                  int ldb, float beta, float *c, int ldc) {
    cblas_sgemm(order, transA, transB, m, n, k, alpha, a, lda, b, ldb, beta, c, ldc);
}

void cactus_sgemv(enum CBLAS_ORDER order, enum CBLAS_TRANSPOSE transA, int m, int n, float alpha,
                  const float *a, int lda, const float *x, int incX, float beta, float *y,
                  int incY) {
    cblas_sgemv(order, transA, m, n, alpha, a, lda, x, incX, beta, y, incY);
}
